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
