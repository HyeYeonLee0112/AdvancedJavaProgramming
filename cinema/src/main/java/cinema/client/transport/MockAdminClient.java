package cinema.client.transport;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.BookingStatsResult;
import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.dto.admin.BookingStatsResult.MovieRow;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.admin.ScreeningResult.Hall;
import cinema.dto.admin.ScreeningStatusResult;
import cinema.dto.admin.ScreeningStatusResult.Status;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

// 서버 없이 관리자 현황과 통계 화면을 개발할 수 있도록 읽기 전용 예시를 제공함
public final class MockAdminClient implements AdminClient {
    // 실제 로그인 세션과 구분해 이 예제 안에서만 조회를 허용함
    public static final String ADMIN_TOKEN = "mock-admin";
    private static final Hall FIRST = new Hall(1, "1관");
    private static final Hall SECOND = new Hall(2, "2관");
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
    private final List<AdminMovieSummary> movies;
    private final List<Status> screenings;
    private final BookingStatsResult stats;

    // 오늘 18시 기준으로 상영 예정·종료·예매 없는 영화를 준비함
    public MockAdminClient() {
        var dune = new AdminMovieSummary(1, "듄", "SF", "12세 이상", 155,
                today.minusDays(7), null, MovieStatus.SHOWING);
        var lalaland = new AdminMovieSummary(5, "라라랜드", "뮤지컬", "12세 이상", 128,
                today.minusDays(14), today.minusDays(1), MovieStatus.ENDED);
        var upcoming = new AdminMovieSummary(2, "극장판 치이카와: 인어 섬의 비밀", "애니메이션", "전체 관람가", 99,
                today.plusDays(1), null, MovieStatus.UPCOMING);
        movies = List.of(dune, upcoming, lalaland);

        // 같은 시각에 시작하는 두 관의 예매 상태와 자정을 넘긴 종영작을 구분함
        LocalDateTime evening = today.atTime(19, 0);
        screenings = List.of(
                screening(101, dune, FIRST, evening, new AudienceCounts(2, 1, 0, 0), 2),
                screening(102, dune, SECOND, evening, new AudienceCounts(0, 0, 0, 0), 0),
                screening(103, lalaland, SECOND, today.minusDays(1).atTime(23, 30),
                        new AudienceCounts(0, 0, 1, 1), 0));

        // 종료된 2인 예매만 누적에 포함하고 취소된 예매 한 건은 별도로 표시함
        stats = new BookingStatsResult(null, List.of(
                new MovieRow(lalaland.movieId(), lalaland.title(), new Counts(2, 1, 2, 1)),
                new MovieRow(dune.movieId(), dune.title(), new Counts(0, 1, 3, 0)),
                new MovieRow(upcoming.movieId(), upcoming.title(), new Counts(0, 0, 0, 0))));
    }

    // A1부터 확정석과 임시 확보석을 순서대로 채우고 같은 관에서는 좌석 번호를 유지함
    private static Status screening(long id, AdminMovieSummary movie, Hall hall, LocalDateTime start,
                                    AudienceCounts audience, int held) {
        var seats = new ArrayList<SeatInfo>();
        long confirmed = audience.total();
        for (int index = 0; index < 48; index++) {
            String row = Character.toString('A' + index / 8);
            int number = index % 8 + 1;
            long seatId = (hall.id() - 1) * 48 + index + 1;
            boolean booked = index < confirmed;
            boolean temporarilyHeld = index >= confirmed && index < confirmed + held;
            SeatStatus state = SeatStatus.AVAILABLE;
            if (booked) {
                state = SeatStatus.CONFIRMED;
            } else if (temporarilyHeld) {
                state = SeatStatus.HELD;
            }
            seats.add(new SeatInfo(seatId, row, number, state));
        }
        return new Status(id, movie.movieId(), movie.title(), hall.id(), hall.name(), start,
                start.plusMinutes(movie.runtimeMinutes()), audience, seats);
    }

    // 토큰을 비우면 만료, 다른 값을 넣으면 권한 거절 화면을 확인할 수 있도록 함
    private static AdminErrorCode checkToken(String token) {
        boolean missing = token == null || token.isBlank();
        if (missing) {
            return AdminErrorCode.SESSION_EXPIRED;
        }
        return ADMIN_TOKEN.equals(token) ? null : AdminErrorCode.ACCESS_DENIED;
    }

    // 회차 선택과 통계에 사용하는 영화 번호를 같은 목록에서 제공함
    @Override
    public AdminMovieListResult listMovies(String token) {
        var error = checkToken(token);
        boolean denied = error != null;
        if (denied) {
            return AdminMovieListResult.failure(error);
        }
        return AdminMovieListResult.success(movies);
    }

    // 상영이 시작된 날짜로 카드를 골라 편성이 없는 날에도 상영관 목록을 제공함
    @Override
    public ScreeningResult listScreenings(String token, LocalDate day) {
        var error = checkToken(token);
        boolean denied = error != null;
        if (denied) {
            return ScreeningResult.failure(error);
        }
        boolean missingDay = day == null;
        if (missingDay) {
            return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
        }
        var cards = new ArrayList<ScreeningCard>();
        for (Status s : screenings) {
            boolean selectedDay = s.start().toLocalDate().equals(day);
            if (selectedDay) {
                boolean started = !s.start().isAfter(today.atTime(18, 0));
                boolean booked = s.confirmed().total() > 0;
                cards.add(new ScreeningCard(s.screeningId(), s.movieId(), s.title(), s.hallId(),
                        s.hall(), s.start(), s.end(), started, booked));
            }
        }
        return ScreeningResult.listed(List.of(FIRST, SECOND), cards);
    }

    // 시간표에서 받은 회차 번호로 해당 관의 인원과 좌석을 반환함
    @Override
    public ScreeningStatusResult getScreeningBookingStatus(String token, long screeningId) {
        var error = checkToken(token);
        boolean denied = error != null;
        if (denied) {
            return ScreeningStatusResult.failure(error);
        }
        boolean invalid = screeningId <= 0;
        if (invalid) {
            return ScreeningStatusResult.failure(AdminErrorCode.INVALID_INPUT);
        }
        for (Status status : screenings) {
            boolean selected = status.screeningId() == screeningId;
            if (selected) {
                return new ScreeningStatusResult(null, status);
            }
        }
        return ScreeningStatusResult.failure(AdminErrorCode.SCREENING_NOT_FOUND);
    }

    // 영화별 누적 관객 내림차순으로 정렬된 예시를 반환함
    @Override
    public BookingStatsResult getBookingStats(String token) {
        var error = checkToken(token);
        boolean denied = error != null;
        if (denied) {
            return BookingStatsResult.failure(error);
        }
        return stats;
    }

    // 읽기 전용 예시에서 영화 등록을 거절함
    @Override
    public AdminMovieSaveResult registerMovie(String token, RegisterMovieRequest request) {
        return AdminMovieSaveResult.failure(AdminErrorCode.ACCESS_DENIED);
    }

    // 예시 영화의 종영일 변경을 거절함
    @Override
    public AdminMovieSaveResult updateEndDate(String token, long movieId, LocalDate endDate) {
        return AdminMovieSaveResult.failure(AdminErrorCode.ACCESS_DENIED);
    }

    // 예시 영화의 즉시 종영을 거절함
    @Override
    public AdminMovieSaveResult retireMovie(String token, long movieId) {
        return AdminMovieSaveResult.failure(AdminErrorCode.ACCESS_DENIED);
    }

    // 예시 시간표에 회차를 추가하지 않도록 거절함
    @Override
    public ScreeningResult createScreening(String token, long movieId, ScreeningEdit edit) {
        return ScreeningResult.failure(AdminErrorCode.ACCESS_DENIED);
    }

    // 예시 회차의 이동과 편집을 거절함
    @Override
    public ScreeningResult updateScreening(String token, long screeningId, ScreeningEdit edit) {
        return ScreeningResult.failure(AdminErrorCode.ACCESS_DENIED);
    }

    // 예시 회차 삭제를 거절함
    @Override
    public ScreeningResult deleteScreening(String token, long screeningId) {
        return ScreeningResult.failure(AdminErrorCode.ACCESS_DENIED);
    }
}
