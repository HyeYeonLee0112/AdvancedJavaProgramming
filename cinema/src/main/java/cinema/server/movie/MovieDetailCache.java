package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

// 같은 영화의 상세 요청이 겹치면 DB를 한 번만 읽고, 성공 결과를 일정 시간 재사용함.
final class MovieDetailCache {

    // 영화 ID로 조회한 행을 상세 응답으로 변환하는 MovieService.loadDetail을 전달받음
    @FunctionalInterface
    interface Loader {
        // id는 movies.id. 상영 중인 영화가 없으면 빈 Optional을 반환함.
        Optional<MovieDetail> load(long id) throws SQLException;
    }

    // 영화 한 편에 대한 조회 작업 한 건과 그 결과의 만료 여부를 판단할 정보를 담음.
    private static final class Entry {
        // 같은 영화의 요청들이 함께 사용함. 조회가 끝나면 get()으로 결과를 꺼냄.
        final FutureTask<Optional<MovieDetail>> task;

        // 조회가 자정을 지나 완료돼도 요청을 시작한 날짜를 기준으로 만료를 판단함
        final LocalDate day;

        // 성공 결과를 처음 보관한 시점. 현재 nanoTime()에서 빼서 경과 시간을 구함.
        long completedAt;

        // 영화 상세를 찾고 completedAt까지 기록하면 true로 바뀜.
        boolean cached;

        // 첫 요청과 후속 요청이 공유할 작업을 보관함.
        Entry(FutureTask<Optional<MovieDetail>> task, LocalDate day) {
            this.day = day;
            this.task = task;
        }
    }

    // 키는 영화 ID, 값은 해당 영화의 조회 작업임.
    private final Map<Long, Entry> entries = new HashMap<>();
    private final Loader loader;
    private final Supplier<LocalDate> currentDate;
    // 성공 결과를 재사용할 수 있는 기간. 단위는 나노초임.
    private final long ttlNanos;

    // 영화관의 날짜가 바뀌면 전날의 상세 정보를 다시 조회함
    MovieDetailCache(Loader loader, Duration ttl) {
        this(loader, ttl, () -> LocalDate.now(ZoneId.of("Asia/Seoul")));
    }

    // 자정 경계 검증에서는 직접 날짜를 지정하고 유효시간은 기존처럼 나노초로 계산함
    MovieDetailCache(Loader loader, Duration ttl, Supplier<LocalDate> currentDate) {
        this.currentDate = currentDate;
        this.loader = loader;
        this.ttlNanos = ttl.toNanos();
    }

    // 해당 영화의 기존 작업만 분리해 다음 요청부터 변경된 내용을 새로 조회하게 함
    void invalidate(long id) {
        synchronized (entries) {
            entries.remove(id);
        }
    }

    // 영화 ID에 해당하는 상세를 반환함. 기존 조회가 진행 중이면 그 결과를 기다림.
    Optional<MovieDetail> get(long id) throws SQLException {
        Entry entry;

        // 확인과 등록을 같은 락으로 묶어 두 요청이 같은 영화의 작업을 따로 만드는 것을 막음.
        synchronized (entries) {
            entry = entries.get(id);
            LocalDate today = currentDate.get();
            boolean newDay = entry != null && !today.equals(entry.day);
            boolean expired = entry != null && entry.cached
                    && System.nanoTime() - entry.completedAt >= ttlNanos;
            boolean needsLoad = entry == null || newDay || expired;
            if (needsLoad) {
                entry = new Entry(new FutureTask<>(() -> loader.load(id)), today);
                entries.put(id, entry);
            }
        }

        // DB를 읽는 동안 다른 영화도 조회할 수 있도록 락 밖에서 실행함.
        // 여러 요청이 같은 task의 run()을 호출해도 loader.load(id)는 한 번만 실행됨.
        entry.task.run();
        try {
            Optional<MovieDetail> movie = entry.task.get();
            synchronized (entries) {
                boolean missing = movie.isEmpty();
                if (missing) {
                    // 없는 영화는 보관하지 않아 다음 요청에서 다시 조회함.
                    entries.remove(id, entry);
                } else {
                    boolean firstSuccess = !entry.cached;
                    if (firstSuccess) {
                        // 처음 성공했을 때만 기록하므로 다시 읽어도 유효시간이 늘어나지 않음.
                        entry.completedAt = System.nanoTime();
                        entry.cached = true;
                    }
                }
            }
            return movie;
        } catch (InterruptedException interrupted) {
            // 이 요청의 대기만 중단함. 다른 요청이 기다리는 공유 작업은 유지함.
            Thread.currentThread().interrupt();
            throw new SQLException("영화 조회 대기가 중단됐습니다.", interrupted);
        } catch (ExecutionException failed) {
            synchronized (entries) {
                // 실패한 작업만 제거함. 같은 영화 ID에 이미 등록된 새 작업은 유지함.
                entries.remove(id, entry);
            }
            throw new SQLException("영화 상세 조회에 실패했습니다.", failed.getCause());
        }
    }
}
