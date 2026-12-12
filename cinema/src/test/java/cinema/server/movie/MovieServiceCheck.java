package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieSummary;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

// DB 대신 조회 횟수를 세는 함수를 사용해 영화 상세 캐시와 재시도를 검증함
public final class MovieServiceCheck {
    // 서버를 실행하지 않고 상세 조회의 공유·만료·변경·실패 처리를 확인함
    public static void main(String[] args) throws Exception {
        checkSharedDetail();
        checkInvalidationDuringLoad();
        checkExpiryAndRetry();
        checkMidnightExpiry();
        System.out.println("PASS 영화 상세 동시 조회, 개별 갱신, 시간·날짜 만료와 오류 후 재조회");
    }

    // 자정에 종영한 영화는 5분이 지나지 않아도 전날 상세를 재사용하지 않는지 확인함
    private static void checkMidnightExpiry() {
        LocalDate lastDay = LocalDate.of(2026, 12, 20);
        var today = new AtomicReference<>(lastDay);
        var calls = new AtomicInteger();
        var service = new MovieService(new MovieDetailCache(id -> {
            int version = calls.incrementAndGet();
            boolean ended = today.get().isAfter(lastDay);
            return ended ? Optional.empty() : Optional.of(detail(id, version));
        }, Duration.ofMinutes(5), today::get));

        check(service.getMovie(1).success() && service.getMovie(1).success(), "종영 당일 상세 조회");
        check(calls.get() == 1, "같은 날 캐시 재사용");
        today.set(lastDay.plusDays(1));
        check(service.getMovie(1).errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "자정 이후 종영작 제외");
        check(calls.get() == 2, "날짜가 바뀐 첫 요청에서 재조회");
    }

    // 같은 영화의 요청은 한 번만 조회하고 변경한 영화만 다시 불러오는지 확인함
    private static void checkSharedDetail() throws Exception {
        var calls = new AtomicInteger();
        var ready = new CountDownLatch(4);
        var cache = new MovieDetailCache(id -> {
            int version = calls.incrementAndGet();
            awaitRequests(ready);
            return Optional.of(detail(id, version));
        }, Duration.ofMinutes(5));
        var service = new MovieService(cache);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var requests = new ArrayList<Future<MovieDetail>>();
            for (int i = 0; i < 4; i++) {
                requests.add(pool.submit(() -> {
                    ready.countDown();
                    return service.getMovie(1).movie();
                }));
            }
            for (var request : requests) {
                check(detail(1, 1).equals(request.get(5, TimeUnit.SECONDS)), "동시 요청 결과 일치");
            }
        }
        check(calls.get() == 1, "같은 영화의 동시 조회 1회");
        var other = service.getMovie(2);
        service.invalidateMovie(1);
        check(other.success() && other.equals(service.getMovie(2)), "다른 영화 캐시 유지");
        check(detail(1, 3).equals(service.getMovie(1).movie()) && calls.get() == 3, "변경한 영화만 재조회");
    }

    // 영화 정보 변경 전에 시작한 느린 조회가 새 결과를 덮어쓰지 않는지 확인함
    private static void checkInvalidationDuringLoad() throws Exception {
        var started = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var service = new MovieService(new MovieDetailCache(id -> {
            int version = calls.incrementAndGet();
            boolean oldRequest = version == 1;
            if (oldRequest) {
                started.countDown();
                awaitRequests(resume);
            }
            return Optional.of(detail(id, version));
        }, Duration.ofMinutes(5)));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var old = pool.submit(() -> service.getMovie(1));
            try {
                awaitRequests(started);
                service.invalidateMovie(1);
                check(detail(1, 2).equals(service.getMovie(1).movie()), "변경 뒤 최신 상세 조회");
            } finally {
                resume.countDown();
            }
            check(old.get(5, TimeUnit.SECONDS).success(), "이전 요청 완료");
            check(detail(1, 2).equals(service.getMovie(1).movie()) && calls.get() == 2, "최신 상세 유지");
        }
    }

    // 실패와 빈 결과는 캐시에 남기지 않고 만료된 성공 결과도 다시 조회함
    private static void checkExpiryAndRetry() {
        var calls = new AtomicInteger();
        var service = new MovieService(new MovieDetailCache(id -> {
            int attempt = calls.incrementAndGet();
            return switch (attempt) {
                case 1 -> throw new SQLException("재시도 검증용 조회 실패");
                case 2 -> Optional.empty();
                default -> Optional.of(detail(id, attempt));
            };
        }, Duration.ofMinutes(5)));
        check(service.getMovie(0).errorCode() == MovieErrorCode.INVALID_INPUT, "잘못된 번호는 조회 생략");
        check(service.getMovie(1).errorCode() == MovieErrorCode.SERVER_ERROR, "조회 오류 구분");
        check(service.getMovie(1).errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "없는 영화 구분");
        check(service.getMovie(1).success() && calls.get() == 3, "오류와 빈 결과 이후 재조회");

        // 실제로 5분간 기다리지 않고 유효시간을 0으로 설정해 만료 경계를 확인함
        var expired = new MovieService(new MovieDetailCache(
                id -> Optional.of(detail(id, calls.incrementAndGet())), Duration.ZERO));
        check(expired.getMovie(1).success() && expired.getMovie(1).success() && calls.get() == 5, "만료 후 재조회");
    }

    // 조회가 실행된 횟수를 줄거리에 넣어 어느 시점의 결과인지 구분함
    private static MovieDetail detail(long id, int version) {
        var summary = new MovieSummary(id, "영화", "", "", "드라마", "전체 관람가",
                100, "", LocalDate.of(2026, 1, 1), false, null, null);
        return new MovieDetail(summary, "줄거리 " + version, "", "");
    }

    // 동시 요청을 기다리는 시간을 제한하고 중단된 경우 원인을 보존함
    private static void awaitRequests(CountDownLatch latch) throws SQLException {
        try {
            boolean ready = latch.await(5, TimeUnit.SECONDS);
            check(ready, "동시 요청 대기 시간 초과");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new SQLException("동시 요청 검증 중단", error);
        }
    }

    // 예상과 다른 첫 동작에서 검사를 중단함
    private static void check(boolean passed, String description) {
        if (!passed) {
            throw new AssertionError(description);
        }
    }
}
