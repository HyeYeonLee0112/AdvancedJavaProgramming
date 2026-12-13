package cinema.client.transport;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.BookingStatsResult;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.admin.ScreeningStatusResult;
import cinema.protocol.AdminMovieProtocol;
import cinema.protocol.AdminScreeningProtocol;
import cinema.protocol.BookingStatsProtocol;
import cinema.protocol.ScreeningStatusProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.time.LocalDate;

// 관리자 영화 관리와 상영 편성, 회차 현황, 통계 요청을 소켓으로 전송하고 응답을 복원함
public final class SocketAdminClient implements AdminClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 연결한 뒤 모든 요청의 앞부분인 명령과 토큰을 순서대로 전송함
    private DataOutputStream start(Socket socket, String command, String token) throws IOException {
        socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        var out = new DataOutputStream(socket.getOutputStream());
        out.writeUTF(command);
        out.writeUTF(token == null ? "" : token);
        return out;
    }

    // 관리자 목록에는 영화 번호나 날짜를 보내지 않고 목록 응답만 읽음
    @Override
    public AdminMovieListResult listMovies(String token) {
        try (var socket = new Socket()) {
            start(socket, AdminMovieProtocol.LIST, token).flush();
            return AdminMovieProtocol.readList(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return AdminMovieListResult.failure(AdminErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return AdminMovieListResult.failure(AdminErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return AdminMovieListResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 등록 요청을 전송하기 전 기본 입력을 검사함
    @Override
    public AdminMovieSaveResult registerMovie(String token, RegisterMovieRequest request) {
        boolean invalid = request == null || !request.isValid();
        if (invalid) {
            return AdminMovieSaveResult.failure(AdminErrorCode.INVALID_INPUT);
        }
        return save(AdminMovieProtocol.REGISTER, token, request, 0, null);
    }

    // 종영일을 비울 때도 변경 명령을 사용함
    @Override
    public AdminMovieSaveResult updateEndDate(String token, long movieId, LocalDate endDate) {
        return save(AdminMovieProtocol.UPDATE, token, null, movieId, endDate);
    }

    // 즉시 종영은 별도 명령으로 구분함
    @Override
    public AdminMovieSaveResult retireMovie(String token, long movieId) {
        return save(AdminMovieProtocol.RETIRE, token, null, movieId, null);
    }

    // 연결이 끊긴 경우 이미 등록됐을 수 있으므로 자동으로 다시 보내지 않음
    // 명령마다 필요한 입력만 기록하고 세 명령의 공통 저장 응답을 읽음
    private AdminMovieSaveResult save(String command, String token, RegisterMovieRequest request,
                                      long movieId, LocalDate endDate) {
        try (var socket = new Socket()) {
            var out = start(socket, command, token);
            switch (command) {
                case AdminMovieProtocol.REGISTER -> AdminMovieProtocol.writeRegistration(out, request);
                case AdminMovieProtocol.UPDATE -> {
                    out.writeLong(movieId);
                    AdminMovieProtocol.writeDate(out, endDate);
                }
                case AdminMovieProtocol.RETIRE -> out.writeLong(movieId);
                default -> throw new IllegalArgumentException("알 수 없는 저장 명령입니다.");
            }
            out.flush();
            return AdminMovieProtocol.readSave(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return AdminMovieSaveResult.failure(AdminErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return AdminMovieSaveResult.failure(AdminErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return AdminMovieSaveResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 편성일을 보내 전체 상영관과 당일 회차를 조회함
    @Override
    public ScreeningResult listScreenings(String token, LocalDate day) {
        return schedule(AdminScreeningProtocol.LIST, token, day, 0, null);
    }

    // 추가할 영화 번호와 편집 값을 전송함
    @Override
    public ScreeningResult createScreening(String token, long movieId, ScreeningEdit edit) {
        return schedule(AdminScreeningProtocol.CREATE, token, null, movieId, edit);
    }

    // 편집 양식과 드래그 모두 원본 회차 번호와 변경할 위치를 전송함
    @Override
    public ScreeningResult updateScreening(String token, long screeningId, ScreeningEdit edit) {
        return schedule(AdminScreeningProtocol.UPDATE, token, null, screeningId, edit);
    }

    // 삭제할 회차는 편집 값 없이 번호만 전송함
    @Override
    public ScreeningResult deleteScreening(String token, long screeningId) {
        return schedule(AdminScreeningProtocol.DELETE, token, null, screeningId, null);
    }

    // 기존 관리자 연결 설정을 공유하고 저장 결과가 불분명한 연결 오류에는 자동 재시도를 하지 않음
    private ScreeningResult schedule(
            String command, String token, LocalDate day, long id, ScreeningEdit edit
    ) {
        // 전송에 필요한 날짜 또는 번호와 편집 값이 있는지 연결 전에 확인함
        boolean listing = AdminScreeningProtocol.LIST.equals(command);
        boolean needsEdit = AdminScreeningProtocol.CREATE.equals(command)
                || AdminScreeningProtocol.UPDATE.equals(command);
        boolean invalidTarget = listing ? day == null : id <= 0;
        boolean invalidEdit = needsEdit && (edit == null || !edit.valid());
        boolean invalid = invalidTarget || invalidEdit;
        if (invalid) {
            return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
        }

        try (var socket = new Socket()) {
            var out = start(socket, command, token);
            if (listing) {
                out.writeUTF(day.toString());
            } else {
                out.writeLong(id);
                if (needsEdit) {
                    AdminScreeningProtocol.writeEdit(out, edit);
                }
            }
            out.flush();
            return AdminScreeningProtocol.read(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return ScreeningResult.failure(AdminErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return ScreeningResult.failure(AdminErrorCode.NETWORK_ERROR);
        } catch (DateTimeException | IllegalArgumentException malformed) {
            return ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 같은 시각에 상영하는 다른 관과 구분할 수 있도록 선택한 회차 번호를 전송함
    @Override
    public ScreeningStatusResult getScreeningBookingStatus(String sessionToken, long screeningId) {
        try (var socket = new Socket()) {
            var out = start(socket, ScreeningStatusProtocol.COMMAND, sessionToken);
            out.writeLong(screeningId);
            out.flush();
            return ScreeningStatusProtocol.read(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return ScreeningStatusResult.failure(AdminErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return ScreeningStatusResult.failure(AdminErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return ScreeningStatusResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 전체 영화 통계이므로 회차나 날짜 없이 명령과 관리자 토큰만 전송함
    @Override
    public BookingStatsResult getBookingStats(String sessionToken) {
        try (var socket = new Socket()) {
            start(socket, BookingStatsProtocol.COMMAND, sessionToken).flush();
            return BookingStatsProtocol.read(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return BookingStatsResult.failure(AdminErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return BookingStatsResult.failure(AdminErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException malformed) {
            return BookingStatsResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }
}
