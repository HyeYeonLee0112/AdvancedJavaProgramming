package cinema.protocol;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.math.BigDecimal;

// 서버와 클라이언트가 영화 정보를 같은 순서와 자료형으로 쓰고 읽게 함.
public final class MovieProtocol {
    public static final String LIST_MOVIES = "LIST_MOVIES";
    public static final String GET_MOVIE = "GET_MOVIE";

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
}