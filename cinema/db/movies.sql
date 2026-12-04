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

-- 기존 영화가 있으면 제목과 줄거리 등 이미 저장한 정보를 유지함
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

SELECT id, title, release_date, is_rerelease, audience_count, score
FROM movies WHERE is_showing = TRUE ORDER BY id;
