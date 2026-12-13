package cinema.server.db;

// 고객의 신규 예매에 쓰는 판매 조건만 공유함. 영화는 m, 회차는 s라는 별칭을 사용함
public final class MovieSaleSql {
    // DB의 오늘 날짜가 개봉일과 종영일 사이이고 관리자가 판매를 중단하지 않은 영화만 포함함
    public static final String MOVIE_ON_SALE = """
            m.is_showing = TRUE
              AND %s
            """.formatted(inSalePeriod("CURRENT_DATE")).stripTrailing();

    // 편성에서 제외되지 않은 회차의 시작일을 확인하고 시작 시각에 따른 마감은 서비스에서 구분함
    public static final String SCREENING_ON_SALE = """
            s.removed_at IS NULL
              AND %s
              AND %s
            """.formatted(MOVIE_ON_SALE, inSalePeriod("DATE(s.starts_at)")).stripTrailing();

    // 좌석 확보 시 회차를 잠그고 편성 제외 여부를 확인한 뒤 실제 시작일을 두 자리에 각각 바인딩함
    public static final String LOCKED_SCREENING_ON_SALE = """
            %s
              AND %s
            """.formatted(MOVIE_ON_SALE, inSalePeriod("?")).stripTrailing();

    private MovieSaleSql() {}

    // 개봉일과 종영일 당일을 포함하고 종영일 미정도 허용함. 날짜 식은 클래스 내부의 고정 SQL만 사용함
    private static String inSalePeriod(String dateExpression) {
        return """
                m.release_date <= %s
                  AND (m.end_date IS NULL OR m.end_date >= %s)
                """.formatted(dateExpression, dateExpression).stripTrailing();
    }
}
