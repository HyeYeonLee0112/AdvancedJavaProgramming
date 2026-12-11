package cinema.dto.booking;

// 조회 성공 시 계산된 금액을 전달하고 실패 시 오류 이유를 전달함
public record QuoteResult(boolean success, PriceQuote quote, QuoteErrorCode errorCode) {
    // 성공 응답에는 금액만, 실패 응답에는 오류만 담도록 확인함
    public QuoteResult {
        boolean invalidResult = success ? quote == null || errorCode != null
                : quote != null || errorCode == null;
        if (invalidResult) {
            throw new IllegalArgumentException("금액 조회 결과와 오류 코드가 일치하지 않습니다.");
        }
    }

    // 견적을 반환할 수 없는 이유로 실패 응답을 구성함
    public static QuoteResult failure(QuoteErrorCode errorCode) {
        return new QuoteResult(false, null, errorCode);
    }
}
