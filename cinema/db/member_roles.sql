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
