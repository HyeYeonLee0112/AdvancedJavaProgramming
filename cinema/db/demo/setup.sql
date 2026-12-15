-- 주의: 전체 실행 시 기존 cinema의 회원·영화·상영 일정·예매 등 9개 테이블의 데이터를 모두 교체함
-- 먼저 서버와 클라이언트를 종료하고 필요한 자료를 백업함. 기존 cinema만 사용하며 별도 DB는 생성하지 않음
-- 설치와 동시에 한국 시간 오늘 기준으로 초기화함. 이후 재시연 시 reset.sql을 사용함
SET NAMES utf8mb4;
USE cinema;

-- 테이블이 없는 cinema에서만 최초 스키마를 구성함
DROP PROCEDURE IF EXISTS cinema.install_demo_schema;
DELIMITER $$
CREATE PROCEDURE cinema.install_demo_schema()
SQL SECURITY INVOKER
setup: BEGIN
    -- 이미 테이블이 있으면 구조 변경을 건너뛰고 아래 초기화 단계에서 필수 테이블을 검증함
    IF EXISTS (SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()) THEN
        LEAVE setup;
    END IF;

    CREATE TABLE IF NOT EXISTS members (
        id BIGINT NOT NULL AUTO_INCREMENT,
        email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        display_name VARCHAR(50) NOT NULL,
        password_salt VARBINARY(16) NOT NULL,
        password_hash VARBINARY(32) NOT NULL,
        password_iterations INT UNSIGNED NOT NULL,
        PRIMARY KEY (id),
        CONSTRAINT uq_members_email UNIQUE (email)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- members.sql을 적용한 스키마에서 기존 회원과 신규 회원의 기본 권한을 CUSTOMER로 설정함
    SET @add_member_role = IF(
        EXISTS (
            SELECT 1
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'members'
              AND COLUMN_NAME = 'member_role'
        ),
        'DO 0',
        'ALTER TABLE members
         ADD COLUMN member_role ENUM(''CUSTOMER'', ''ADMIN'') NOT NULL DEFAULT ''CUSTOMER'''
    );

    -- 권한 열이 이미 있으면 기존 회원의 권한을 유지함
    PREPARE member_role_migration FROM @add_member_role;
    EXECUTE member_role_migration;
    DEALLOCATE PREPARE member_role_migration;

    -- 영화 테이블을 준비하고 없는 시연 데이터와 정렬값을 채움
    CREATE TABLE IF NOT EXISTS movies (
        id BIGINT NOT NULL AUTO_INCREMENT,
        title VARCHAR(160) NOT NULL,
        english_title VARCHAR(160) NOT NULL DEFAULT '',
        search_alias VARCHAR(160) NOT NULL DEFAULT '',
        genre VARCHAR(40) NOT NULL,
        rating VARCHAR(30) NOT NULL,
        runtime_minutes SMALLINT UNSIGNED NOT NULL,
        poster_ref VARCHAR(255) NOT NULL DEFAULT '',
        synopsis VARCHAR(1500) NOT NULL,
        release_date DATE NOT NULL,
        is_rerelease BOOLEAN NOT NULL DEFAULT FALSE,
        official_url VARCHAR(512) NOT NULL DEFAULT '',
        backdrop_ref VARCHAR(255) NOT NULL DEFAULT '',
        is_showing BOOLEAN NOT NULL DEFAULT TRUE,
        audience_count BIGINT NULL,
        score DECIMAL(4,2) NULL,
        PRIMARY KEY (id)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- 이전 스키마에는 누적 관객 수나 평점 열이 없을 수 있어 빠진 열만 추가함
    SET @missing_movie_columns = CONCAT_WS(', ',
        IF(EXISTS (
            SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'movies' AND COLUMN_NAME = 'audience_count'
        ), NULL, 'ADD COLUMN audience_count BIGINT NULL'),
        IF(EXISTS (
            SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'movies' AND COLUMN_NAME = 'score'
        ), NULL, 'ADD COLUMN score DECIMAL(4,2) NULL')
    );
    SET @movie_upgrade_sql = IF(@missing_movie_columns = '', 'DO 0',
        CONCAT('ALTER TABLE movies ', @missing_movie_columns));
    PREPARE movie_upgrade FROM @movie_upgrade_sql;
    EXECUTE movie_upgrade;
    DEALLOCATE PREPARE movie_upgrade;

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

    -- 상영관별 좌석과 상영 회차 테이블을 준비함
    CREATE TABLE IF NOT EXISTS auditoriums (
        auditorium_id BIGINT NOT NULL AUTO_INCREMENT,
        name VARCHAR(40) NOT NULL,
        PRIMARY KEY (auditorium_id),
        UNIQUE (name)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    CREATE TABLE IF NOT EXISTS seats (
        seat_id BIGINT NOT NULL AUTO_INCREMENT,
        auditorium_id BIGINT NOT NULL,
        seat_row VARCHAR(4) NOT NULL,
        seat_number SMALLINT UNSIGNED NOT NULL,
        PRIMARY KEY (seat_id),
        UNIQUE (auditorium_id, seat_row, seat_number),
        UNIQUE (auditorium_id, seat_id),
        FOREIGN KEY (auditorium_id) REFERENCES auditoriums (auditorium_id)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    CREATE TABLE IF NOT EXISTS screenings (
        screening_id BIGINT NOT NULL AUTO_INCREMENT,
        movie_id BIGINT NOT NULL,
        auditorium_id BIGINT NOT NULL,
        starts_at DATETIME NOT NULL,
        PRIMARY KEY (screening_id),
        UNIQUE (auditorium_id, starts_at),
        UNIQUE (auditorium_id, screening_id),
        INDEX (starts_at, screening_id),
        FOREIGN KEY (movie_id) REFERENCES movies (id),
        FOREIGN KEY (auditorium_id) REFERENCES auditoriums (auditorium_id)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- 한 회차의 한 좌석은 확보 또는 확정 중 하나의 상태만 가짐
    CREATE TABLE IF NOT EXISTS seat_claims (
        screening_id BIGINT NOT NULL,
        seat_id BIGINT NOT NULL,
        auditorium_id BIGINT NOT NULL,
        claim_state ENUM('HELD', 'CONFIRMED') NOT NULL,
        expires_at DATETIME NULL,
        PRIMARY KEY (screening_id, seat_id),
        FOREIGN KEY (auditorium_id, screening_id)
            REFERENCES screenings (auditorium_id, screening_id),
        FOREIGN KEY (auditorium_id, seat_id)
            REFERENCES seats (auditorium_id, seat_id),
        CHECK ((claim_state = 'HELD' AND expires_at IS NOT NULL)
            OR (claim_state = 'CONFIRMED' AND expires_at IS NULL))
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- showtimes.sql 적용 후 실행함. 이전 회차를 보관하고 현재 회차만 관과 시작 시각의 중복을 제한함
    -- 편성 변경 시 원본의 관과 시각은 그대로 두고 removed_at을 기록한 뒤 새 회차 번호를 발급함

    -- 기존 관과 시작 시각을 묶은 고유 조건의 실제 이름을 찾음
    SET @old_slot = (
        SELECT INDEX_NAME
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 'screenings'
          AND NON_UNIQUE = 0
        GROUP BY INDEX_NAME
        HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
               = 'auditorium_id,starts_at'
    );

    -- 보관된 회차의 active_slot은 NULL이므로 같은 관과 시작 시각에 새 회차를 등록할 수 있게 함
    -- 기존 제약이 없으면 이미 변경된 테이블을 다시 수정하지 않도록 건너뜀
    SET @ddl = IF(@old_slot IS NULL, 'DO 0', CONCAT(
        'ALTER TABLE screenings DROP INDEX `', REPLACE(@old_slot, '`', '``'), '`, ',
        'ADD COLUMN removed_at DATETIME NULL, ',
        'ADD COLUMN active_slot TINYINT GENERATED ALWAYS AS ',
        '(IF(removed_at IS NULL, 1, NULL)) STORED, ',
        'ADD UNIQUE KEY uq_active_slot (auditorium_id, starts_at, active_slot)'
    ));

    -- 기존 고유 조건을 새 조건으로 한 번에 교체해 좌석 점유에 필요한 다른 키를 유지함
    PREPARE schedule_migration FROM @ddl;
    EXECUTE schedule_migration;
    DEALLOCATE PREPARE schedule_migration;

    -- 회원, 결제 시도, 회차, 관람 인원과 최초 만료 시각을 확보 번호에 연결함
    CREATE TABLE IF NOT EXISTS seat_holds (
        hold_id BIGINT NOT NULL AUTO_INCREMENT,
        member_id BIGINT NOT NULL,
        attempt_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        screening_id BIGINT NOT NULL,
        seat_key VARCHAR(119) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        general_count TINYINT UNSIGNED NOT NULL,
        youth_count TINYINT UNSIGNED NOT NULL,
        senior_count TINYINT UNSIGNED NOT NULL,
        preferential_count TINYINT UNSIGNED NOT NULL,
        expires_at DATETIME NOT NULL,
        PRIMARY KEY (hold_id),
        UNIQUE (member_id, attempt_id),
        UNIQUE (screening_id, hold_id),
        FOREIGN KEY (member_id) REFERENCES members (id),
        FOREIGN KEY (screening_id) REFERENCES screenings (screening_id)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- 기존 점유 데이터는 보존하고, 새 임시 확보가 어느 시도에 속하는지 기록함
    SET @add_seat_hold_link = IF(
        EXISTS (
            SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'seat_claims' AND COLUMN_NAME = 'hold_id'
        ),
        'DO 0',
        'ALTER TABLE seat_claims ADD COLUMN hold_id BIGINT NULL,
         ADD CONSTRAINT fk_seat_claims_hold FOREIGN KEY (screening_id, hold_id)
         REFERENCES seat_holds (screening_id, hold_id)'
    );
    PREPARE seat_hold_migration FROM @add_seat_hold_link;
    EXECUTE seat_hold_migration;
    DEALLOCATE PREPARE seat_hold_migration;

    -- 예매와 예매 좌석을 저장하고 좌석 확보에 직접 해제한 시각을 추가함
    -- members.sql, movies.sql, showtimes.sql, seat_holds.sql 순서로 적용한 뒤 실행함

    -- 예매 당시의 인원·수단·금액을 한 건으로 보관하고 같은 확보의 중복 확정을 막음
    CREATE TABLE IF NOT EXISTS bookings (
        booking_id BIGINT NOT NULL AUTO_INCREMENT,
        booking_no VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        member_id BIGINT NOT NULL,
        screening_id BIGINT NOT NULL,
        hold_id BIGINT NOT NULL,
        general_count TINYINT UNSIGNED NOT NULL,
        youth_count TINYINT UNSIGNED NOT NULL,
        senior_count TINYINT UNSIGNED NOT NULL,
        preferential_count TINYINT UNSIGNED NOT NULL,
        payment_method ENUM('CARD', 'BANK_TRANSFER', 'SAMSUNG_PAY', 'KAKAO_PAY') NOT NULL,
        unit_price INT UNSIGNED NOT NULL,
        base_amount INT UNSIGNED NOT NULL,
        discount_amount INT UNSIGNED NOT NULL,
        total_amount INT UNSIGNED NOT NULL,
        discount_rate TINYINT UNSIGNED NOT NULL,
        status ENUM('ACTIVE', 'CANCELLED') NOT NULL DEFAULT 'ACTIVE',
        booked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
        PRIMARY KEY (booking_id),
        UNIQUE (booking_no),
        UNIQUE (hold_id),
        FOREIGN KEY (member_id) REFERENCES members (id),
        FOREIGN KEY (screening_id, hold_id) REFERENCES seat_holds (screening_id, hold_id),
        CHECK (general_count + youth_count + senior_count + preferential_count BETWEEN 1 AND 6),
        CHECK (discount_rate <= 100 AND base_amount = total_amount + discount_amount)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- 예매 당시 좌석명을 보관해 점유 해제 후에도 내역에 표시함
    CREATE TABLE IF NOT EXISTS booking_seats (
        booking_id BIGINT NOT NULL,
        seat_id BIGINT NOT NULL,
        seat_name VARCHAR(12) NOT NULL,
        PRIMARY KEY (booking_id, seat_id),
        FOREIGN KEY (booking_id) REFERENCES bookings (booking_id),
        FOREIGN KEY (seat_id) REFERENCES seats (seat_id)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

    -- MVP 1 예매는 NULL로 보존하고 MVP 2 요청은 회원별로 중복 저장을 막음
    SET @add_booking_request_key = IF(
        EXISTS (
            SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bookings' AND COLUMN_NAME = 'request_key'
        ),
        'DO 0',
        'ALTER TABLE bookings
         ADD COLUMN request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
         ADD CONSTRAINT uq_bookings_member_request UNIQUE (member_id, request_key)'
    );

    PREPARE booking_request_migration FROM @add_booking_request_key;
    EXECUTE booking_request_migration;
    DEALLOCATE PREPARE booking_request_migration;

    -- 최초 만료 시각을 유지하면서 직접 해제한 시각을 별도로 기록함
    SET @add_seat_hold_release_time = IF(
        EXISTS (
            SELECT 1 FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'seat_holds' AND COLUMN_NAME = 'released_at'
        ),
        'DO 0',
        'ALTER TABLE seat_holds ADD COLUMN released_at DATETIME NULL'
    );

    PREPARE seat_hold_release_migration FROM @add_seat_hold_release_time;
    EXECUTE seat_hold_release_migration;
    DEALLOCATE PREPARE seat_hold_release_migration;
END$$
DELIMITER ;

-- 테이블 생성은 최초 설치에만 사용하고 데이터 초기화와 분리함
CALL cinema.install_demo_schema();
DROP PROCEDURE cinema.install_demo_schema;

-- 설치와 반복 초기화에서 같은 데이터를 생성하며 호출한 계정의 권한으로 실행함
DROP PROCEDURE IF EXISTS cinema.reset_cinema_demo;
DELIMITER $$
CREATE PROCEDURE cinema.reset_cinema_demo()
SQL SECURITY INVOKER
BEGIN
    DECLARE original_zone VARCHAR(64) DEFAULT @@session.time_zone;
    DECLARE original_safe_updates BOOLEAN DEFAULT @@session.sql_safe_updates;
    DECLARE today DATE;
    DECLARE mina_salt BINARY(16) DEFAULT UNHEX('C2A01E98D2192612A1462933D1166323');
    DECLARE mina_hash BINARY(32) DEFAULT UNHEX('1C121B1C988BA4F574AA78003F5CDC4836B6B66C770C347C72406692D1B3381C');
    DECLARE jake_salt BINARY(16) DEFAULT UNHEX('2A1FAE8EE5D0E2B3511600E8E7239560');
    DECLARE jake_hash BINARY(32) DEFAULT UNHEX('B31F02685E0094BC64F4546B595F3E13877DD8BD49BEF4FB5001B5107DB0E2DA');
    DECLARE admin_salt BINARY(16) DEFAULT UNHEX('EA4084C2C5E5A20D5D2034496E9CA453');
    DECLARE admin_hash BINARY(32) DEFAULT UNHEX('0F2859BD126418607942DD64792EF3501F62B2E213C538A421DFD2035D184631');
    -- 초기화 도중 검증이 실패하면 삭제 전 상태와 Workbench 설정을 복구함
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        SET SESSION sql_safe_updates = original_safe_updates;
        SET SESSION time_zone = original_zone;
        DROP TEMPORARY TABLE IF EXISTS demo_tickets, demo_guests;
        RESIGNAL;
    END;

    -- 지정한 cinema 스키마와 트랜잭션을 지원하는 아홉 개 테이블을 확인함
    IF DATABASE() <> 'cinema' OR (
        SELECT COUNT(*) FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = DATABASE() AND ENGINE = 'InnoDB'
          AND TABLE_NAME IN ('members','movies','auditoriums','seats','screenings',
                             'seat_holds','seat_claims','bookings','booking_seats')
    ) <> 9 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'cinema의 필수 테이블 9개와 InnoDB 설정을 확인하세요.';
    END IF;

    -- 한국 시간으로 실행일을 고정하고 작업 중에만 전체 데이터 갱신을 허용함
    SET SESSION time_zone = '+09:00';
    SET today = CURRENT_DATE;
    SET SESSION sql_safe_updates = 0;
    START TRANSACTION;
    -- 참조되는 원본보다 연결된 데이터를 먼저 지우며 외래 키 검사는 계속 유지함
    DELETE FROM booking_seats;
    DELETE FROM seat_claims;
    DELETE FROM bookings;
    DELETE FROM seat_holds;
    DELETE FROM screenings;
    DELETE FROM seats;
    DELETE FROM auditoriums;
    DELETE FROM movies;
    DELETE FROM members;
    -- 기본 영화 5편을 지정된 영화 번호로 등록함
    INSERT INTO movies (
        id, title, english_title, search_alias, genre, rating, runtime_minutes, poster_ref,
        synopsis, release_date, is_rerelease, official_url, backdrop_ref, is_showing
    ) VALUES
        (1, '듄', 'DUNE', '', 'SF', '12세 이상', 155, '/movies/dune.jpg', '사막 행성 아라키스로 향한 폴 아트레이데스가 거대한 권력 다툼과 자신의 운명에 맞서는 SF 영화입니다.', '2026-11-11', TRUE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/84945', '/movies/dune-hero.jpg', TRUE),
        (2, '극장판 치이카와: 인어 섬의 비밀', '', 'CHIIKAWA', '애니메이션', '전체 관람가', 99, '/movies/chiikawa.jpg', '수상한 초대장을 받은 치이카와와 친구들이 낯선 섬으로 향하며 벌어지는 모험을 그린 애니메이션입니다.', '2026-09-30', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001367', '', TRUE),
        (3, '폴2: 데드포인트', 'FALL 2: DEADPOINT', '', '스릴러', '15세 이상', 98, '/movies/fall2.jpg', '해발 3,300미터의 위험한 산을 배경으로, 극한의 높이에서 살아남으려는 인물들의 사투를 그린 스릴러입니다.', '2026-11-11', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001322', '', TRUE),
        (4, '최종면접', '', '', '미스터리', '15세 이상', 107, '/movies/final-interview.jpg', '한 명의 합격자를 가려야 하는 최종면접에서 지원자들의 숨겨진 비밀이 드러나는 미스터리 영화입니다.', '2026-11-04', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001550', '', TRUE),
        (5, '라라랜드', 'LA LA LAND', '', '뮤지컬', '12세 이상', 128, '/movies/lalaland.jpg', '재즈 연주자 세바스찬과 배우 지망생 미아가 서로의 꿈과 사랑을 함께 그려 가는 뮤지컬 영화입니다.', '2026-11-11', TRUE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/79273', '', TRUE)
    ON DUPLICATE KEY UPDATE id = movies.id;

    -- 시연용 정렬값은 비어 있는 경우에만 채움
    UPDATE movies
    SET audience_count = COALESCE(audience_count, CASE id
            WHEN 1 THEN 150000 WHEN 2 THEN 80000 WHEN 3 THEN 80000 WHEN 5 THEN 95000 END),
        score = COALESCE(score, CASE id
            WHEN 1 THEN 8.50 WHEN 2 THEN 9.00 WHEN 3 THEN 7.50 WHEN 5 THEN 9.00 END)
    WHERE id IN (1, 2, 3, 5);

    -- 6~10번은 재상영작, 11~13번은 종영작으로 구성함
    -- 개봉일·종영일·평점과 정렬용 관객 수는 검색·정렬 시연을 위한 예시값임
    -- 추가 작품의 포스터는 초기 데이터 준비 후 연결함
    INSERT INTO movies (
        id, title, english_title, search_alias, genre, rating, runtime_minutes, synopsis,
        release_date, end_date, is_rerelease, is_showing, audience_count, score
    ) VALUES
        (6, '인셉션', 'INCEPTION', '인셉숀', 'SF', '12세 이상', 148,
         '꿈속에서 비밀을 훔치는 코브가 한 사람의 무의식에 새로운 생각을 심는 임무를 맡는다.',
         CURRENT_DATE - INTERVAL 25 DAY, NULL, TRUE, TRUE, 132000, 9.20),
        (7, '코코', 'COCO', '미겔', '애니메이션', '전체 관람가', 105,
         '음악가를 꿈꾸는 미겔이 죽은 자들의 세상에서 가족의 비밀을 찾아 나선다.',
         CURRENT_DATE - INTERVAL 18 DAY, NULL, TRUE, TRUE, 74000, 8.90),
        (8, '극한직업', 'EXTREME JOB', '극한 직업', '코미디', '15세 이상', 111,
         '잠복 수사를 위해 치킨집을 인수한 형사들이 뜻밖의 맛집을 운영하게 된다.',
         CURRENT_DATE - INTERVAL 14 DAY, NULL, TRUE, TRUE, 67000, 8.10),
        (9, '너의 이름은.', 'YOUR NAME', '너의이름은', '애니메이션', '12세 이상', 106,
         '서로의 몸이 바뀌는 두 학생이 기억을 단서로 상대를 찾아 나선다.',
         CURRENT_DATE - INTERVAL 12 DAY, NULL, TRUE, TRUE, 57000, 8.60),
        (10, '인터스텔라', 'INTERSTELLAR', '쿠퍼', 'SF', '12세 이상', 169,
         '인류가 살아갈 새로운 행성을 찾기 위해 쿠퍼가 지구에 가족을 남겨 두고 우주로 향한다.',
         CURRENT_DATE - INTERVAL 21 DAY, NULL, TRUE, TRUE, 126000, 9.40),
        (11, '기생충', 'PARASITE', '', '드라마', '15세 이상', 132,
         '기우가 과외 교사로 일하게 되면서 두 가족의 삶이 얽히기 시작한다.',
         CURRENT_DATE - INTERVAL 45 DAY, CURRENT_DATE - INTERVAL 2 DAY, TRUE, FALSE, 138000, 9.10),
        (12, '부산행', 'TRAIN TO BUSAN', '부산 행', '스릴러', '15세 이상', 118,
         '부산으로 향하는 열차 안에서 승객들이 살아남기 위해 힘을 합친다.',
         CURRENT_DATE - INTERVAL 35 DAY, CURRENT_DATE - INTERVAL 3 DAY, TRUE, FALSE, 82000, 8.40),
        (13, '소울', 'SOUL', '픽사', '애니메이션', '전체 관람가', 100,
         '재즈 피아니스트 조가 우연히 만난 영혼과 함께 일상의 의미를 발견한다.',
         CURRENT_DATE - INTERVAL 40 DAY, CURRENT_DATE - INTERVAL 4 DAY, TRUE, FALSE, 94000, 8.80);

    -- 오늘부터 3일 동안 상영할 영화와 좌석을 준비함
    INSERT INTO auditoriums (name) VALUES ('1관'), ('2관'), ('3관'), ('4관')
    ON DUPLICATE KEY UPDATE name = auditoriums.name;

    -- Swing 화면의 A~F행과 1~8열에 맞춰 모든 상영관의 빠진 좌석을 추가함
    INSERT INTO seats (auditorium_id, seat_row, seat_number)
    SELECT a.auditorium_id, r.seat_row, n.seat_number
    FROM auditoriums a
    CROSS JOIN (
        SELECT 'A' AS seat_row
        UNION ALL SELECT 'B'
        UNION ALL SELECT 'C'
        UNION ALL SELECT 'D'
        UNION ALL SELECT 'E'
        UNION ALL SELECT 'F'
    ) r
    CROSS JOIN (
        SELECT 1 AS seat_number
        UNION ALL SELECT 2
        UNION ALL SELECT 3
        UNION ALL SELECT 4
        UNION ALL SELECT 5
        UNION ALL SELECT 6
        UNION ALL SELECT 7
        UNION ALL SELECT 8
    ) n
    ORDER BY a.auditorium_id, r.seat_row, n.seat_number
    ON DUPLICATE KEY UPDATE seat_id = seats.seat_id;

    -- 기존 movies.id를 참조하고 같은 관·시작 시각의 회차는 다시 만들지 않음
    INSERT INTO screenings (movie_id, auditorium_id, starts_at)
    SELECT m.id, a.auditorium_id,
           TIMESTAMP(DATE_ADD(today, INTERVAL d.day_no DAY), slot.clock_time)
    FROM (
        SELECT 2 AS movie_id, '1관' AS hall, '09:00:00' AS clock_time
        UNION ALL SELECT 6, '1관', '11:15:00'
        UNION ALL SELECT 4, '1관', '15:00:00'
        UNION ALL SELECT 1, '1관', '19:00:00'
        UNION ALL SELECT 8, '1관', '22:15:00'
        UNION ALL SELECT 7, '2관', '09:00:00'
        UNION ALL SELECT 3, '2관', '12:00:00'
        UNION ALL SELECT 9, '2관', '15:30:00'
        UNION ALL SELECT 1, '2관', '19:00:00'
        UNION ALL SELECT 5, '2관', '23:00:00'
        UNION ALL SELECT 10, '3관', '09:30:00'
        UNION ALL SELECT 5, '3관', '13:00:00'
        UNION ALL SELECT 2, '3관', '16:00:00'
        UNION ALL SELECT 8, '3관', '18:30:00'
        UNION ALL SELECT 6, '3관', '21:00:00'
        UNION ALL SELECT 9, '4관', '09:00:00'
        UNION ALL SELECT 4, '4관', '11:30:00'
        UNION ALL SELECT 7, '4관', '14:00:00'
        UNION ALL SELECT 3, '4관', '17:00:00'
        UNION ALL SELECT 10, '4관', '20:00:00'
    ) slot
    JOIN movies m ON m.id = slot.movie_id
    JOIN auditoriums a ON a.name = slot.hall
    CROSS JOIN (SELECT 0 AS day_no UNION ALL SELECT 1 UNION ALL SELECT 2) d
    WHERE m.is_showing = TRUE
    ON DUPLICATE KEY UPDATE screening_id = screenings.screening_id;

    -- 최초 설치와 초기화 때 같은 시연 계정 세 개를 생성함
    INSERT INTO members (email, display_name, member_role, password_salt, password_hash, password_iterations)
    VALUES
        ('mina@demo.test', 'mina', 'CUSTOMER', mina_salt, mina_hash, 600000),
        ('jake@demo.test', 'jake', 'CUSTOMER', jake_salt, jake_hash, 600000),
        ('admin@demo.test', '영화관 관리자', 'ADMIN', admin_salt, admin_hash, 600000);
    -- 미리 준비한 시연 계정의 역할을 검사하고 실제 회원의 권한은 변경하지 않음
    IF (SELECT COUNT(*) FROM members
        WHERE email IN ('mina@demo.test', 'jake@demo.test') AND member_role = 'CUSTOMER') <> 2
       OR NOT EXISTS (SELECT 1 FROM members WHERE email = 'admin@demo.test' AND member_role = 'ADMIN') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '시연 관람객 2명과 관리자 1명을 먼저 준비하세요.';
    END IF;

    -- 내일의 예매 경쟁용 회차와 시간표 편집용 회차를 확인함
    IF (SELECT COUNT(*)
        FROM screenings s
        JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
        JOIN movies m ON m.id = s.movie_id
        WHERE a.name = '2관' AND s.removed_at IS NULL AND m.is_showing = TRUE
          AND m.release_date <= today AND (m.end_date IS NULL OR m.end_date > today)
          AND ((s.movie_id = 5 AND s.starts_at = TIMESTAMP(today + INTERVAL 1 DAY, '23:00:00'))
            OR (s.movie_id = 3 AND s.starts_at = TIMESTAMP(today + INTERVAL 1 DAY, '12:00:00')))) <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '내일 2관의 라라랜드와 폴2 기본 회차를 확인하세요.';
    END IF;

    -- 예매별 좌석 범위와 인원 유형을 한 번만 정의하고 저장 시 실제 좌석 번호를 조회함
    CREATE TEMPORARY TABLE demo_tickets (
        no INT PRIMARY KEY,
        hall VARCHAR(40) NOT NULL DEFAULT '1관',
        email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        movie_id BIGINT NOT NULL,
        starts_at DATETIME NOT NULL,
        seat_row VARCHAR(4) NOT NULL,
        first_seat INT NOT NULL,
        adults INT NOT NULL, youth INT NOT NULL, seniors INT NOT NULL, special INT NOT NULL,
        status VARCHAR(10) NOT NULL,
        screening_id BIGINT, member_id BIGINT, seat_key VARCHAR(119),
        attempt CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
        booked DATETIME
    ) ENGINE = InnoDB;

    -- 두 회원 모두 듄과 치이카와의 관람 기록을 갖게 하고 취소 1건은 통계에서 따로 세도록 준비함
    INSERT INTO demo_tickets (no, email, movie_id, starts_at, seat_row, first_seat,
                              adults, youth, seniors, special, status, attempt)
    VALUES
        (1, 'mina@demo.test', 1, TIMESTAMP(today - INTERVAL 1 DAY, '19:00:00'), 'C', 2, 2, 1, 0, 0, 'ACTIVE', UUID()),
        (2, 'jake@demo.test', 1, TIMESTAMP(today - INTERVAL 1 DAY, '19:00:00'), 'D', 6, 1, 0, 0, 0, 'ACTIVE', UUID()),
        (3, 'mina@demo.test', 2, TIMESTAMP(today - INTERVAL 1 DAY, '09:00:00'), 'B', 1, 1, 1, 0, 0, 'ACTIVE', UUID()),
        (4, 'jake@demo.test', 2, TIMESTAMP(today - INTERVAL 1 DAY, '09:00:00'), 'E', 3, 1, 0, 0, 0, 'ACTIVE', UUID()),
        (5, 'jake@demo.test', 2, TIMESTAMP(today - INTERVAL 1 DAY, '09:00:00'), 'F', 1, 2, 0, 0, 0, 'CANCELLED', UUID()),
        (6, 'mina@demo.test', 1, TIMESTAMP(today + INTERVAL 1 DAY, '19:00:00'), 'C', 3, 2, 1, 1, 0, 'ACTIVE', UUID()),
        (7, 'jake@demo.test', 1, TIMESTAMP(today + INTERVAL 1 DAY, '19:00:00'), 'D', 4, 1, 0, 0, 1, 'ACTIVE', UUID());

    -- 누적 관객 집계용으로 이미 상영이 끝난 어제 오전과 저녁 회차를 추가함
    INSERT INTO screenings (movie_id, auditorium_id, starts_at)
    SELECT DISTINCT d.movie_id, a.auditorium_id, d.starts_at
    FROM demo_tickets d
    JOIN auditoriums a ON a.name = '1관'
    WHERE d.starts_at < today
      AND NOT EXISTS (
          SELECT 1 FROM screenings s
          WHERE s.auditorium_id = a.auditorium_id AND s.starts_at = d.starts_at
            AND s.removed_at IS NULL
      );

    -- 영화 13편에 각 1개씩 과거 회차를 만들고 관별로 날짜를 나눠 중복을 피함
    -- 11~13번 종영작도 상영을 마친 회차의 확정 인원을 누적 관객에 포함함
    INSERT INTO screenings (movie_id, auditorium_id, starts_at)
    SELECT m.id, a.auditorium_id,
           TIMESTAMP(TIMESTAMPADD(DAY, -2 - FLOOR((m.id - 1) / 4), today),
                     MAKETIME(9 + MOD(m.id - 1, 4) * 3, 0, 0))
    FROM movies m
    JOIN auditoriums a ON a.name = CONCAT(1 + MOD(m.id - 1, 4), '관')
    WHERE m.id BETWEEN 1 AND 13
    ORDER BY m.id;

    -- 두 관람객의 내역에 통계용 예매가 섞이지 않도록 별도 가상 회원을 사용함
    CREATE TEMPORARY TABLE demo_guests (
        seq INT PRIMARY KEY,
        email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin UNIQUE
    ) ENGINE = InnoDB;

    -- 한 행에 네 자리씩 두 묶음, 총 12개 묶음을 각기 다른 관람객으로 배정함
    INSERT INTO demo_guests (seq, email)
    SELECT n, CONCAT('guest', LPAD(n, 2, '0'), '@demo.invalid')
    FROM (
        SELECT 1 AS n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8
        UNION ALL SELECT 9 UNION ALL SELECT 10 UNION ALL SELECT 11 UNION ALL SELECT 12
    ) numbers;

    -- 통계 전용 회원은 로그인에 쓰지 않으므로 무작위 솔트와 해시만 저장함
    INSERT INTO members (email, display_name, member_role, password_salt, password_hash, password_iterations)
    SELECT email, CONCAT('관객 ', seq), 'CUSTOMER', RANDOM_BYTES(16), RANDOM_BYTES(32), 600000
    FROM demo_guests;

    -- 종료 회차와 내일·모레 3관의 오후 회차를 채움. 동시 예매·시간표 수정·종영·듄 조회용 회차는 그대로 유지함
    -- 좌석별로 1~4명씩 배정하고 일부 예매를 취소 상태로 남겨 확정·취소가 모두 집계되도록 함
    INSERT INTO demo_tickets (no, email, movie_id, starts_at, hall, seat_row, first_seat,
                              adults, youth, seniors, special, status, attempt)
    SELECT 100 * s.screening_id + g.seq, g.email, s.movie_id, s.starts_at, a.name,
           CHAR(65 + FLOOR((g.seq - 1) / 2) USING ascii), IF(MOD(g.seq, 2) = 1, 1, 5),
           1 + MOD(g.seq + s.movie_id, 2), IF(MOD(g.seq, 3) = 0, 1, 0),
           IF(MOD(g.seq, 4) = 1, 1, 0), IF(MOD(g.seq, 5) = 0, 1, 0),
           IF(MOD(g.seq + s.movie_id, 8) = 0, 'CANCELLED', 'ACTIVE'), UUID()
    FROM screenings s
    JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
    JOIN demo_guests g ON g.seq <= 4 + MOD(s.movie_id * 5, 9)
    WHERE (s.starts_at < today - INTERVAL 1 DAY
           OR (a.name = '3관' AND DATE(s.starts_at) > today AND HOUR(s.starts_at) >= 13))
      AND s.removed_at IS NULL;

    -- 실제 좌석 ID를 오름차순으로 묶어 Java의 seatKey 형식과 맞춤
    UPDATE demo_tickets d FORCE INDEX (PRIMARY)
    JOIN members u ON u.email = d.email
    JOIN auditoriums a ON a.name = d.hall
    JOIN screenings s ON s.movie_id = d.movie_id AND s.auditorium_id = a.auditorium_id
                     AND s.starts_at = d.starts_at AND s.removed_at IS NULL
    SET d.screening_id = s.screening_id, d.member_id = u.id,
        d.booked = TIMESTAMPADD(MINUTE, MOD(d.no, 60), TIMESTAMP(DATE(d.starts_at) - INTERVAL 3 DAY, '08:00:00')),
        d.seat_key = (
            SELECT GROUP_CONCAT(t.seat_id ORDER BY t.seat_id)
            FROM seats t
            WHERE t.auditorium_id = a.auditorium_id AND t.seat_row = d.seat_row
              AND t.seat_number >= d.first_seat
              AND t.seat_number < d.first_seat + d.adults + d.youth + d.seniors + d.special
        )
    WHERE d.no > 0;

    -- 결제 1분 전에 확보했으므로 5분 확보 기한은 결제 4분 뒤로 기록함
    INSERT INTO seat_holds (member_id, attempt_id, screening_id, seat_key,
                            general_count, youth_count, senior_count, preferential_count, expires_at)
    SELECT member_id, attempt, screening_id, seat_key, adults, youth, seniors, special, booked + INTERVAL 4 MINUTE
    FROM demo_tickets;

    -- 미리 만든 오전·저녁 예매는 1인 12,000원으로 저장하고 심야 할인은 시연 중 서버가 계산함
    INSERT INTO bookings (booking_no, member_id, screening_id, hold_id, general_count, youth_count,
                          senior_count, preferential_count, payment_method, unit_price, base_amount,
                          discount_amount, total_amount, discount_rate, status, booked_at, request_key)
    SELECT CONCAT('B-', UUID()), d.member_id, d.screening_id, h.hold_id,
           d.adults, d.youth, d.seniors, d.special, 'CARD', 12000,
           12000 * (d.adults + d.youth + d.seniors + d.special), 0,
           12000 * (d.adults + d.youth + d.seniors + d.special), 0, d.status, d.booked, UUID()
    FROM demo_tickets d
    JOIN seat_holds h ON h.member_id = d.member_id AND h.attempt_id = d.attempt;

    -- 취소된 예매도 당시 좌석명은 내역에 남김
    INSERT INTO booking_seats (booking_id, seat_id, seat_name)
    SELECT b.booking_id, t.seat_id, CONCAT(t.seat_row, t.seat_number)
    FROM bookings b
    JOIN seat_holds h ON h.hold_id = b.hold_id
    JOIN screenings s ON s.screening_id = b.screening_id
    JOIN seats t ON t.auditorium_id = s.auditorium_id AND FIND_IN_SET(t.seat_id, h.seat_key) > 0;

    -- 결제를 취소한 좌석은 점유하지 않도록 확정 건만 기록함
    INSERT INTO seat_claims (screening_id, seat_id, auditorium_id, claim_state, expires_at, hold_id)
    SELECT b.screening_id, bs.seat_id, s.auditorium_id, 'CONFIRMED', NULL, b.hold_id
    FROM bookings b
    JOIN booking_seats bs ON bs.booking_id = b.booking_id
    JOIN screenings s ON s.screening_id = b.screening_id
    WHERE b.status = 'ACTIVE';

    -- 4개 관과 좌석 192개, 하루 20회차와 상영작 10편, 종영작 3편이 준비되었는지 확인함
    IF (SELECT COUNT(*) FROM auditoriums) <> 4
       OR (SELECT COUNT(*) FROM seats) <> 192
       OR (SELECT COUNT(*) FROM movies WHERE is_showing = FALSE AND end_date < today) <> 3
       OR (SELECT COUNT(*) FROM (
               SELECT DATE(starts_at)
               FROM screenings
               WHERE starts_at >= today AND starts_at < today + INTERVAL 3 DAY
               GROUP BY DATE(starts_at)
               HAVING COUNT(*) = 20 AND COUNT(DISTINCT movie_id) = 10 AND COUNT(DISTINCT auditorium_id) = 4
           ) days_ready) <> 3 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '상영관 또는 상영 편성이 시연 계획과 다릅니다.';
    END IF;

    -- 자정을 넘기는 회차까지 고려해 각 관에 시간이 겹치는 회차가 있는지 검사함
    IF EXISTS (
        SELECT 1
        FROM screenings s
        JOIN movies m ON m.id = s.movie_id
        JOIN screenings n ON n.auditorium_id = s.auditorium_id
                         AND n.starts_at > s.starts_at
                         AND n.starts_at < TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '같은 상영관에서 회차가 겹칩니다.';
    END IF;

    -- 각 예매의 인원과 지정 좌석이 일치하고 취소된 좌석이 점유되지 않았는지 확인함
    IF (SELECT COUNT(*) FROM demo_tickets) <> (SELECT COUNT(*) FROM bookings)
       OR EXISTS (
           SELECT 1 FROM bookings b
           WHERE (SELECT COUNT(*) FROM booking_seats t WHERE t.booking_id = b.booking_id)
                 <> b.general_count + b.youth_count + b.senior_count + b.preferential_count
              OR (SELECT COUNT(*) FROM seat_claims c WHERE c.hold_id = b.hold_id)
                 <> IF(b.status = 'ACTIVE', b.general_count + b.youth_count + b.senior_count + b.preferential_count, 0)
       ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '예매 내역과 실제 좌석 점유가 일치하지 않습니다.';
    END IF;

    -- 통계 전용 회원 배정표를 제거함
    DROP TEMPORARY TABLE demo_guests;

    -- 현재 연결에서 사용한 임시 목록을 정리함
    DROP TEMPORARY TABLE demo_tickets;

    -- 초기화한 영화의 추가 포스터 경로를 채움
    UPDATE cinema.movies
    SET poster_ref = CASE
        WHEN id = 6 AND title = '인셉션' THEN '/movies/inception.jpg'
        WHEN id = 7 AND title = '코코' THEN '/movies/coco.jpg'
        WHEN id = 8 AND title = '극한직업' THEN '/movies/extreme-job.jpg'
        WHEN id = 9 AND title = '너의 이름은.' THEN '/movies/your-name.jpg'
        WHEN id = 10 AND title = '인터스텔라' THEN '/movies/interstellar.jpg'
        WHEN id = 11 AND title = '기생충' THEN '/movies/parasite.jpg'
        WHEN id = 12 AND title = '부산행' THEN '/movies/train-to-busan.jpg'
        WHEN id = 13 AND title = '소울' THEN '/movies/soul.jpg'
        ELSE poster_ref
    END
    WHERE id BETWEEN 6 AND 13
      AND poster_ref = '';

    -- 계정·영화·편성·예매 검증을 모두 마친 뒤 변경을 확정함
    COMMIT;
    SET SESSION sql_safe_updates = original_safe_updates;

    -- 관람객 두 명의 예매 영화 수와 관리자 권한을 확인함
    SELECT m.email, m.member_role, COUNT(DISTINCT CASE WHEN b.status = 'ACTIVE' THEN s.movie_id END) AS 예매영화수
    FROM cinema.members m
    LEFT JOIN cinema.bookings b ON b.member_id = m.id
    LEFT JOIN cinema.screenings s ON s.screening_id = b.screening_id
    WHERE m.email IN ('mina@demo.test','jake@demo.test','admin@demo.test')
    GROUP BY m.id, m.email, m.member_role
    ORDER BY m.id;

    -- 날짜와 상영관을 포함해 시연할 세 회차의 실제 잔여석을 보여 줌
    SELECT m.title AS 영화, a.name AS 상영관, s.starts_at AS 시작,
           COUNT(c.seat_id) AS 점유석, COUNT(t.seat_id) - COUNT(c.seat_id) AS 잔여석
    FROM cinema.screenings s
    JOIN cinema.movies m ON m.id = s.movie_id
    JOIN cinema.auditoriums a ON a.auditorium_id = s.auditorium_id
    JOIN cinema.seats t ON t.auditorium_id = s.auditorium_id
    LEFT JOIN cinema.seat_claims c ON c.screening_id = s.screening_id AND c.seat_id = t.seat_id
        AND (c.claim_state = 'CONFIRMED' OR c.expires_at > CURRENT_TIMESTAMP)
    WHERE s.removed_at IS NULL AND DATE(s.starts_at) = CURRENT_DATE + INTERVAL 1 DAY
      AND ((m.id IN (3,5) AND a.name = '2관') OR (m.id = 1 AND a.name = '1관'))
    GROUP BY s.screening_id, m.title, a.name, s.starts_at
    ORDER BY s.starts_at;

    -- 상영작 수, 상영관 수, 일별 회차 수를 날짜별로 확인함
    SELECT DATE(starts_at) AS 상영일, COUNT(DISTINCT movie_id) AS 상영작,
           COUNT(DISTINCT auditorium_id) AS 상영관, COUNT(*) AS 회차
    FROM cinema.screenings
    WHERE starts_at >= CURRENT_DATE AND starts_at < CURRENT_DATE + INTERVAL 3 DAY
      AND removed_at IS NULL
    GROUP BY DATE(starts_at)
    ORDER BY 상영일;

    -- 현재 종영일은 영화 상태에만 사용하고 종료한 회차의 확정 인원은 계속 집계함
    SELECT m.title AS 영화,
           IF(m.is_showing AND (m.end_date IS NULL OR m.end_date >= CURRENT_DATE), '상영 중', '종영') AS 상태,
           SUM(IF(b.status = 'ACTIVE'
               AND TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) <= CURRENT_TIMESTAMP,
               b.general_count + b.youth_count + b.senior_count + b.preferential_count, 0)) AS 누적관객,
           COUNT(IF(b.status = 'ACTIVE', 1, NULL)) AS 확정건수,
           SUM(IF(b.status = 'ACTIVE', b.general_count + b.youth_count + b.senior_count + b.preferential_count, 0)) AS 확정인원,
           COUNT(IF(b.status = 'CANCELLED', 1, NULL)) AS 취소건수
    FROM cinema.movies m
    LEFT JOIN cinema.screenings s ON s.movie_id = m.id
    LEFT JOIN cinema.bookings b ON b.screening_id = s.screening_id
    GROUP BY m.id, m.title, m.is_showing, m.end_date
    ORDER BY 누적관객 DESC, m.id;

    -- 관리자 화면의 전체 합계를 예매 건별로 다시 집계함
    SELECT SUM(IF(b.status = 'ACTIVE'
                  AND TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) <= CURRENT_TIMESTAMP,
                  b.general_count + b.youth_count + b.senior_count + b.preferential_count, 0)) AS 누적관객,
           SUM(b.status = 'ACTIVE') AS 확정건수,
           SUM(IF(b.status = 'ACTIVE', b.general_count + b.youth_count + b.senior_count + b.preferential_count, 0)) AS 확정인원,
           SUM(b.status = 'CANCELLED') AS 취소건수
    FROM cinema.bookings b
    JOIN cinema.screenings s ON s.screening_id = b.screening_id
    JOIN cinema.movies m ON m.id = s.movie_id;
    SET SESSION time_zone = original_zone;
END$$
DELIMITER ;

-- 설치 직후 기존 cinema 데이터를 전부 교체하고 결과 표를 반환함
CALL cinema.reset_cinema_demo();
