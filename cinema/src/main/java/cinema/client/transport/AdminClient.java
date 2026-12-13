package cinema.client.transport;

import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningResult;
import java.time.LocalDate;

// 관리자 로그인에서 받은 세션 토큰으로 영화 관리와 상영 편성 작업을 요청함
public interface AdminClient {
    // 개봉 예정작과 종영작을 포함한 전체 영화 목록을 요청함
    AdminMovieListResult listMovies(String sessionToken);

    // 새 영화를 등록하고 저장된 영화 번호를 확인함
    AdminMovieSaveResult registerMovie(String sessionToken, RegisterMovieRequest request);

    // 마지막 상영일을 변경하거나 null을 전달해 종영일을 미정으로 설정함
    AdminMovieSaveResult updateEndDate(String sessionToken, long movieId, LocalDate endDate);

    // 기존 영화와 예매 내역을 유지하면서 신규 판매를 즉시 중지하도록 요청함
    AdminMovieSaveResult retireMovie(String sessionToken, long movieId);

    // 전체 상영관과 선택한 날짜에 시작하는 회차 목록을 요청함
    ScreeningResult listScreenings(String sessionToken, LocalDate day);

    // 영화 번호와 편집 양식의 입력값으로 새 회차 등록을 요청함
    ScreeningResult createScreening(String sessionToken, long movieId, ScreeningEdit edit);

    // 기존 회차의 관이나 시작 일시를 변경하고 저장 후 사용할 회차 번호를 확인함
    ScreeningResult updateScreening(String sessionToken, long screeningId, ScreeningEdit edit);

    // 기존 예매 내역을 유지하면서 선택한 회차를 편성표에서 제외하도록 요청함
    ScreeningResult deleteScreening(String sessionToken, long screeningId);
}
