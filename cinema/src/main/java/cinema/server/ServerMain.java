package cinema.server;

import cinema.dto.auth.AuthErrorCode;
import cinema.protocol.AdminMovieProtocol;
import cinema.protocol.AdminScreeningProtocol;
import cinema.protocol.BookingProtocol;
import cinema.protocol.BookingStatsProtocol;
import cinema.protocol.MovieProtocol;
import cinema.protocol.ScreeningStatusProtocol;
import cinema.server.admin.AdminMovieRequestHandler;
import cinema.server.admin.AdminMovieService;
import cinema.server.admin.AdminScreeningRequestHandler;
import cinema.server.admin.AdminScreeningService;
import cinema.server.admin.BookingStatsRequestHandler;
import cinema.server.admin.BookingStatsService;
import cinema.server.admin.ScreeningStatusRequestHandler;
import cinema.server.admin.ScreeningStatusService;
import cinema.server.auth.AuthRequestHandler;
import cinema.server.auth.AuthService;
import cinema.server.booking.BookingRequestHandler;
import cinema.server.booking.BookingService;
import cinema.server.booking.MockPaymentService;
import cinema.server.booking.QuoteRequestHandler;
import cinema.server.booking.QuoteService;
import cinema.server.booking.SeatHoldRequestHandler;
import cinema.server.booking.SeatHoldService;
import cinema.server.booking.SeatPushServer;
import cinema.server.movie.MovieRequestHandler;
import cinema.server.movie.MovieService;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// 클라이언트 연결을 받아 요청 명령을 읽고 해당 핸들러에 처리를 맡김.
public final class ServerMain {
    private static final String LOCAL_ADDRESS = "127.0.0.1";
    private static final int PORT = 5100;
    // 요청을 동시에 처리할 작업 스레드를 4개로 제한함.
    private static final int WORKER_COUNT = 4;

    // accept()가 가져가기 전 연결을 기다리게 할 대기열 크기를 운영체제에 요청함.
    private static final int CONNECTION_BACKLOG = 16;
    // accept()로 받은 연결 중 작업 스레드를 기다리는 요청을 최대 16개 보관함.
    private static final int WORK_QUEUE_CAPACITY = 16;

    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 들어오는 연결을 하나씩 받고 각 연결의 처리를 작업 스레드에 맡김.
    public static void main(String[] args) throws IOException {
        InetAddress loopback = InetAddress.getByName(LOCAL_ADDRESS);

        // 서버 시작 시 한 번만 생성해 모든 요청이 같은 로그인 세션과 영화 상세 캐시를 사용하게 함
        AuthService authService = new AuthService();
        MovieService movieService = new MovieService();
        // 관리자가 영화를 변경하면 고객이 사용하던 상세 캐시에도 변경을 반영함
        AdminMovieService adminMovieService = new AdminMovieService(authService, movieService);
        // 영화 관리와 상영 편성, 회차 현황, 통계에서 같은 관리자 로그인 세션을 확인함
        AdminScreeningService scheduleService = new AdminScreeningService(authService);
        ScreeningStatusService statusService = new ScreeningStatusService(authService);
        BookingStatsService statsService = new BookingStatsService(authService);
        QuoteService quoteService = new QuoteService();
        MockPaymentService paymentService = new MockPaymentService();

        // 확보·해제·확정·취소를 같은 회차의 모든 창에 알리도록 구독 목록을 공유함
        SeatPushServer push = new SeatPushServer();
        SeatHoldService seatHoldService = new SeatHoldService(authService, push);
        BookingService bookingService = new BookingService(authService, paymentService, push);

        // 요청 처리기는 생성자로 받은 서비스에 업무 처리를 맡김
        AuthRequestHandler authHandler = new AuthRequestHandler(authService);
        MovieRequestHandler movieHandler = new MovieRequestHandler(movieService);
        AdminMovieRequestHandler adminHandler = new AdminMovieRequestHandler(adminMovieService);
        AdminScreeningRequestHandler scheduleHandler = new AdminScreeningRequestHandler(scheduleService);
        ScreeningStatusRequestHandler statusHandler = new ScreeningStatusRequestHandler(statusService);
        BookingStatsRequestHandler statsHandler = new BookingStatsRequestHandler(statsService);
        QuoteRequestHandler quoteHandler = new QuoteRequestHandler(quoteService);
        SeatHoldRequestHandler holdHandler = new SeatHoldRequestHandler(seatHoldService);
        BookingRequestHandler bookingHandler = new BookingRequestHandler(bookingService);

        try (ServerSocket listener = new ServerSocket(PORT, CONNECTION_BACKLOG, loopback);
             ServerSocket pushListener = push.start(loopback);
             ThreadPoolExecutor workers = new ThreadPoolExecutor(
                     WORKER_COUNT, WORKER_COUNT, 0, TimeUnit.SECONDS,
                     new ArrayBlockingQueue<>(WORK_QUEUE_CAPACITY))) {
            // 서버가 재시작되면 이전에 확보된 좌석의 만료 알림도 다시 예약함
            try {
                push.restoreExpiries();
            } catch (java.sql.SQLException | IllegalStateException error) {
                System.err.println("기존 좌석 확보의 만료 알림을 복원하지 못했습니다.");
            }
            System.out.println("영화 예매 서버 실행 중 · " + LOCAL_ADDRESS + ":" + PORT);
            System.out.println("좌석 알림 서버 실행 중 · " + pushListener.getLocalPort());

            // 연결을 받는 스레드에 중단 요청이 있는지 반복을 시작할 때마다 확인함.
            while (!Thread.currentThread().isInterrupted()) {
                // 새 연결이 들어올 때까지 기다렸다가 해당 클라이언트와 통신할 소켓을 받음.
                Socket clientSocket = listener.accept();

                try {
                    // 스레드 풀에 처리를 맡기고 main은 다음 연결을 받는 데 집중함.
                    workers.execute(() -> handle(clientSocket, authHandler, movieHandler,
                            quoteHandler, holdHandler, bookingHandler, adminHandler, scheduleHandler,
                            statusHandler, statsHandler));
                } catch (RejectedExecutionException busy) {
                    // 작업 스레드와 대기열이 모두 차서 처리를 맡기지 못하면 이번 소켓을 닫음.
                    clientSocket.close();
                }
            }
        }
    }

    // 연결 하나에서 명령 하나를 읽고 응답한 뒤, try 블록이 끝날 때 소켓을 닫음.
    private static void handle(Socket clientSocket, AuthRequestHandler authHandler,
                               MovieRequestHandler movieHandler, QuoteRequestHandler quoteHandler,
                               SeatHoldRequestHandler holdHandler, BookingRequestHandler bookingHandler,
                               AdminMovieRequestHandler adminHandler, AdminScreeningRequestHandler scheduleHandler,
                               ScreeningStatusRequestHandler statusHandler, BookingStatsRequestHandler statsHandler) {
        try (clientSocket) {
            // 소켓에서 읽을 데이터가 오지 않을 때 최대 5초 동안 기다리도록 설정함.
            clientSocket.setSoTimeout(READ_TIMEOUT_MILLIS);
            DataInputStream input = new DataInputStream(clientSocket.getInputStream());
            DataOutputStream output = new DataOutputStream(clientSocket.getOutputStream());

            // 첫 문자열로 요청 종류를 확인하고, 이어지는 입력값은 각 처리 메서드에서 읽음.
            String command = input.readUTF();
            switch (command) {
                case "SIGN_UP" -> authHandler.signUp(input, output);
                case "LOGIN" -> authHandler.login(input, output);
                case "ADMIN_LOGIN" -> authHandler.loginAdmin(input, output);
                case "LOGOUT" -> authHandler.logout(input, output);
                case AdminMovieProtocol.LIST, AdminMovieProtocol.REGISTER,
                     AdminMovieProtocol.UPDATE, AdminMovieProtocol.RETIRE ->
                        adminHandler.handle(command, input, output);
                case AdminScreeningProtocol.LIST, AdminScreeningProtocol.CREATE,
                     AdminScreeningProtocol.UPDATE, AdminScreeningProtocol.DELETE ->
                        scheduleHandler.handle(command, input, output);
                case ScreeningStatusProtocol.COMMAND -> statusHandler.handle(input, output);
                case BookingStatsProtocol.COMMAND -> statsHandler.handle(input, output);
                case MovieProtocol.LIST_MOVIES -> movieHandler.listMovies(output);
                case MovieProtocol.GET_MOVIE -> movieHandler.getMovie(input, output);
                case MovieProtocol.LIST_SHOWTIMES -> movieHandler.listShowtimes(input, output);
                case MovieProtocol.GET_SEAT_MAP -> movieHandler.getSeatMap(input, output);
                case BookingProtocol.GET_QUOTE -> quoteHandler.getQuote(input, output);
                case BookingProtocol.HOLD_SEATS -> holdHandler.holdSeats(input, output);
                case BookingProtocol.RELEASE_SEAT_HOLD -> holdHandler.releaseSeatHold(input, output);
                case BookingProtocol.CREATE_BOOKING -> bookingHandler.createBooking(input, output);
                case BookingProtocol.FIND_BOOKING_ATTEMPT -> bookingHandler.findBookingAttempt(input, output);
                case BookingProtocol.LIST_MY_BOOKINGS -> bookingHandler.listMyBookings(input, output);
                case BookingProtocol.GET_MY_BOOKING -> bookingHandler.getMyBooking(input, output);
                case BookingProtocol.CANCEL_BOOKING -> bookingHandler.cancelBooking(input, output);
                default -> {
                    output.writeBoolean(false);
                    output.writeUTF(AuthErrorCode.INVALID_INPUT.name());
                }
            }

            // 응답 작성을 마친 뒤 출력 스트림에 남은 데이터를 내보냄.
            output.flush();
        } catch (SocketTimeoutException timeout) {
            System.err.println("요청을 읽는 시간이 초과됐습니다.");
        } catch (IOException error) {
            System.err.println("클라이언트 연결이 종료됐습니다.");
        }
    }
}
