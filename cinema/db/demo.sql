-- 이전 설계서의 경로를 열었을 때 실수로 초기화하지 않도록 실행 파일과 백업 필요성을 안내함
SELECT '기존 cinema 데이터 전체 교체 전 백업하세요. 최초 설치는 demo/setup.sql, 재초기화는 demo/reset.sql입니다. demo/README.md를 먼저 확인하세요.' AS 안내;
