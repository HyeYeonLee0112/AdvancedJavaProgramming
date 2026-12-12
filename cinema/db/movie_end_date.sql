-- movies.sql 적용 후 실행함. 기존 영화와 판매 상태를 유지하면서 마지막 상영일을 추가함
-- 종영일이 미정인 영화는 NULL로 두고, 이미 열이 있으면 저장된 날짜를 유지함
SET @add_movie_end_date = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 'movies'
          AND COLUMN_NAME = 'end_date'
    ),
    'DO 0',
    'ALTER TABLE movies ADD COLUMN end_date DATE NULL'
);

-- 선택한 스키마에 종영일 열이 없을 때만 추가함
PREPARE movie_end_date_migration FROM @add_movie_end_date;
EXECUTE movie_end_date_migration;
DEALLOCATE PREPARE movie_end_date_migration;

-- 개봉 당일에 종영하는 영화는 허용하고 개봉일보다 앞선 종영일은 차단함
SET @add_movie_date_check = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.TABLE_CONSTRAINTS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 'movies'
          AND CONSTRAINT_TYPE = 'CHECK'
          AND CONSTRAINT_NAME = 'chk_movie_dates'
    ),
    'DO 0',
    'ALTER TABLE movies
     ADD CONSTRAINT chk_movie_dates
     CHECK (end_date IS NULL OR end_date >= release_date)'
);

-- 종영일 열만 추가된 상태에서 다시 실행해도 날짜 검사 규칙을 적용함
PREPARE movie_date_check_migration FROM @add_movie_date_check;
EXECUTE movie_date_check_migration;
DEALLOCATE PREPARE movie_date_check_migration;
