package cinema.client.transport;

import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.RegisterMovieRequest;
import java.time.LocalDate;

// 관리자 로그인에서 받은 세션 토큰으로 영화 목록을 조회하고 등록과 종영을 요청함
public interface AdminClient {
    // 개봉 예정작과 종영작을 포함한 전체 영화 목록을 요청함
    AdminMovieListResult listMovies(String sessionToken);

    // 새 영화를 등록하고 저장된 영화 번호를 확인함
    AdminMovieSaveResult registerMovie(String sessionToken, RegisterMovieRequest request);

    // 마지막 상영일을 변경하거나 null을 전달해 종영일을 미정으로 설정함
    AdminMovieSaveResult updateEndDate(String sessionToken, long movieId, LocalDate endDate);

    // 기존 영화와 예매 내역을 유지하면서 신규 판매를 즉시 중지하도록 요청함
    AdminMovieSaveResult retireMovie(String sessionToken, long movieId);
}
