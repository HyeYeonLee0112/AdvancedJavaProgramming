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
