package cinema.protocol;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatStatus;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import cinema.dto.movie.TimeBand;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;

// 서버와 클라이언트가 영화 정보를 같은 순서와 자료형으로 쓰고 읽게 함.
public final class MovieProtocol {
    public static final String LIST_MOVIES = "LIST_MOVIES";
    public static final String GET_MOVIE = "GET_MOVIE";
    public static final String LIST_SHOWTIMES = "LIST_SHOWTIMES";
    public static final String GET_SEAT_MAP = "GET_SEAT_MAP";

    private MovieProtocol() {}

    // 영화 요약을 규격 순서대로 씀.
    public static void writeSummary(DataOutputStream output, MovieSummary movie) throws IOException {
        output.writeLong(movie.movieId());
        output.writeUTF(movie.title());
        output.writeUTF(movie.englishTitle());
        output.writeUTF(movie.searchAlias());
        output.writeUTF(movie.genre());
        output.writeUTF(movie.rating());
        output.writeInt(movie.runtimeMinutes());
        output.writeUTF(movie.posterRef());
        output.writeLong(movie.releaseDate().toEpochDay());
        output.writeBoolean(movie.rerelease());
        // 미집계와 숫자 0을 구분하도록 값의 존재 여부를 먼저 기록함.
        boolean hasCount = movie.audienceCount() != null;
        output.writeBoolean(hasCount);
        if (hasCount) {
            output.writeLong(movie.audienceCount());
        }
        boolean hasScore = movie.score() != null;
        output.writeBoolean(hasScore);
        if (hasScore) {
            output.writeUTF(movie.score().toPlainString());
        }
    }

    // 영화 요약 필드를 규격 순서대로 읽음.
    public static MovieSummary readSummary(DataInputStream input) throws IOException {
        long movieId = input.readLong();
        String title = input.readUTF();
        String englishTitle = input.readUTF();
        String searchAlias = input.readUTF();
        String genre = input.readUTF();
        String rating = input.readUTF();
        int runtimeMinutes = input.readInt();
        String posterRef = input.readUTF();
        LocalDate date = LocalDate.ofEpochDay(input.readLong());
        boolean rerelease = input.readBoolean();
        boolean hasCount = input.readBoolean();
        Long count = hasCount ? input.readLong() : null;
        boolean hasScore = input.readBoolean();
        BigDecimal score = hasScore ? new BigDecimal(input.readUTF()) : null;
        return new MovieSummary(movieId, title, englishTitle, searchAlias, genre,
                rating, runtimeMinutes, posterRef, date, rerelease, count, score);
    }

    // 요약에 줄거리·개봉 정보·이미지 참조값을 이어 씀.
    public static void writeDetail(DataOutputStream output, MovieDetail movie) throws IOException {
        writeSummary(output, movie.summary());
        output.writeUTF(movie.synopsis());
        output.writeUTF(movie.officialUrl());
        output.writeUTF(movie.backdropRef());
    }

    // 요약과 추가 정보를 읽어 상세 응답을 구성함.
    public static MovieDetail readDetail(DataInputStream input) throws IOException {
        MovieSummary summary = readSummary(input);
        String synopsis = input.readUTF();
        String officialUrl = input.readUTF();
        String backdropRef = input.readUTF();
        return new MovieDetail(summary, synopsis, officialUrl, backdropRef);
    }

    // 영화 번호가 있는지 먼저 써서 전체 조회의 null과 영화 번호를 구분함
    public static void writeShowtimeQuery(DataOutputStream output, ShowtimeQuery query) throws IOException {
        boolean hasMovieId = query.movieId() != null;
        output.writeBoolean(hasMovieId);
        if (hasMovieId) {
            output.writeLong(query.movieId());
        }
        output.writeUTF(query.date().toString());
        output.writeUTF(query.timeBand().name());
    }

    // 영화 번호의 존재 여부와 관람일, 시간대를 요청 순서대로 읽음
    public static ShowtimeQuery readShowtimeQuery(DataInputStream input) throws IOException {
        Long movieId = input.readBoolean() ? input.readLong() : null;
        LocalDate date = LocalDate.parse(input.readUTF());
        TimeBand band = TimeBand.valueOf(input.readUTF());
        return new ShowtimeQuery(movieId, date, band);
    }

    // 시작과 종료는 날짜까지 보내 다음 날 종료되는 회차도 복원할 수 있게 함
    public static void writeShowtime(DataOutputStream output, ShowtimeSummary row) throws IOException {
        output.writeLong(row.showtimeId());
        output.writeLong(row.movieId());
        output.writeUTF(row.title());
        output.writeUTF(row.auditoriumName());
        output.writeUTF(row.startsAt().toString());
        output.writeUTF(row.endsAt().toString());
        output.writeInt(row.totalSeats());
        output.writeInt(row.remainingSeats());
        output.writeUTF(row.status().name());
    }

    // 서버가 보낸 순서대로 읽어 회차 한 건을 복원함
    public static ShowtimeSummary readShowtime(DataInputStream input) throws IOException {
        long showtimeId = input.readLong();
        long movieId = input.readLong();
        String title = input.readUTF();
        String auditorium = input.readUTF();
        LocalDateTime startsAt = LocalDateTime.parse(input.readUTF());
        LocalDateTime endsAt = LocalDateTime.parse(input.readUTF());
        int total = input.readInt();
        int remaining = input.readInt();
        ShowtimeStatus status = ShowtimeStatus.valueOf(input.readUTF());
        return new ShowtimeSummary(showtimeId, movieId, title, auditorium,
                startsAt, endsAt, total, remaining, status);
    }

    // 좌석의 번호·행·열·상태를 규격 순서대로 씀
    public static void writeSeat(DataOutputStream output, SeatInfo seat) throws IOException {
        output.writeLong(seat.seatId());
        output.writeUTF(seat.row());
        output.writeInt(seat.number());
        output.writeUTF(seat.status().name());
    }

    // 서버가 보낸 좌석 한 건을 규격 순서대로 읽음
    public static SeatInfo readSeat(DataInputStream input) throws IOException {
        return new SeatInfo(input.readLong(), input.readUTF(), input.readInt(), SeatStatus.valueOf(input.readUTF()));
    }
}
