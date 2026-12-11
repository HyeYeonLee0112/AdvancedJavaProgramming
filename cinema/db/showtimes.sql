-- 상영관은 좌석 배치의 기준이고 회차는 시간표 한 칸을 가리킴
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

START TRANSACTION;
SET @first_day = CURRENT_DATE;

INSERT INTO auditoriums (name) VALUES ('1관'), ('2관')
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
       TIMESTAMP(DATE_ADD(@first_day, INTERVAL d.day_no DAY), slot.clock_time)
FROM (
    SELECT 1 AS movie_id, '1관' AS hall, '19:00:00' AS clock_time
    UNION ALL SELECT 1, '2관', '19:00:00'
    UNION ALL SELECT 2, '1관', '09:00:00'
    UNION ALL SELECT 3, '2관', '12:00:00'
    UNION ALL SELECT 4, '1관', '15:00:00'
    UNION ALL SELECT 5, '2관', '23:00:00'
) slot
JOIN movies m ON m.id = slot.movie_id
JOIN auditoriums a ON a.name = slot.hall
CROSS JOIN (SELECT 0 AS day_no UNION ALL SELECT 1 UNION ALL SELECT 2) d
WHERE m.is_showing = TRUE
ON DUPLICATE KEY UPDATE screening_id = screenings.screening_id;
COMMIT;

SELECT s.screening_id, m.title, a.name, s.starts_at
FROM screenings s
JOIN movies m ON m.id = s.movie_id
JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
WHERE s.starts_at >= @first_day AND s.starts_at < @first_day + INTERVAL 3 DAY
ORDER BY s.starts_at, s.screening_id;
