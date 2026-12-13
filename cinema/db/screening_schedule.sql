-- showtimes.sql 적용 후 실행함. 이전 회차를 보관하고 현재 회차만 관과 시작 시각의 중복을 제한함
-- 편성 변경 시 원본의 관과 시각은 그대로 두고 removed_at을 기록한 뒤 새 회차 번호를 발급함

-- 선택한 테스트 DB와 원래 테이블 정의를 확인함
SELECT DATABASE();
SHOW CREATE TABLE screenings;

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

-- 기존 행은 현재 회차이며 새 제약이 실제로 생겼는지 확인함
SHOW CREATE TABLE screenings;

-- 기존 회차가 현재 편성으로 유지됐는지 앞의 다섯 건으로 확인함
SELECT screening_id, starts_at, removed_at, active_slot
FROM screenings
ORDER BY screening_id
LIMIT 5;
