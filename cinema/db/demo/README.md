# 기존 cinema DB를 영화 예매 시연 상태로 초기화하기

> **주의** · 두 파일 모두 실행 즉시 `cinema`의 기존 회원·영화·상영관·좌석·회차·좌석 점유·임시 확보·예매·예매 좌석 데이터를 전부 교체합니다. 성공 후에는 백업이 있어야 이전 상태로 돌아갈 수 있습니다.

| 언제 실행하나요? | 파일 | 실행 결과 |
| --- | --- | --- |
| 처음 적용하거나 SQL 내용이 변경됐을 때 | [setup.sql](setup.sql) | MySQL에 초기화 절차를 설치하고 즉시 데이터를 교체합니다. 다시 실행해도 전체 교체됩니다. |
| 날짜를 오늘로 맞추거나 발표 연습 후 다시 시작할 때 | [reset.sql](reset.sql) | 설치된 초기화 절차를 호출해 동일한 기준으로 데이터를 다시 만듭니다. |

대상은 **기존 `cinema`**로 고정됩니다. Workbench에서 선택한 기본 스키마와 무관합니다. 다른 DB를 만들거나 이전 시연 DB를 읽지 않습니다. 앱이 이미 `cinema`를 사용한다면 Eclipse 연결 설정을 유지하세요.

## 처음 적용하기

1. 실행 중인 모든 ClientMain과 ServerMain을 종료합니다.
2. MySQL Workbench에서 서버와 같은 로컬 MySQL 8.0 인스턴스에 접속합니다. **Server → Data Export**에서 `cinema` 전체를 선택하고 구조와 데이터를 백업합니다.
3. 다른 작업이 없는 새 연결에서 서버 주소와 포트를 확인합니다. SQL 실행에는 저장 프로시저 생성·삭제·실행, 임시 테이블 생성과 데이터 변경 권한이 필요합니다. 로컬 관리 계정으로 실행할 수 있습니다. 앱의 MySQL 계정은 바꾸지 않아도 됩니다.
4. **File → Open SQL Script**로 [setup.sql](setup.sql)을 엽니다. 선택 영역을 해제하고 **Ctrl + Shift + Enter**로 파일 전체를 한 번 실행합니다. 바로 이어서 reset.sql을 실행할 필요는 없습니다.
5. 하단 **Action Output**의 오류 여부와 마지막 결과 표를 확인합니다. Eclipse에서 ServerMain → ClientMain 순으로 다시 실행합니다.

기존 테이블이 있으면 구조를 유지합니다. `cinema`가 완전히 비어 있을 때만 테이블을 만듭니다. 일부 테이블이 없거나 구조가 오래된 경우 프로젝트의 [DB 설계서](../../../docs/database/design.md)에서 적용 순서를 확인하세요. 실행 중 데이터 입력이나 검증이 실패하면 해당 데이터 변경은 취소됩니다. 테이블과 프로시저 생성은 별도입니다.

## 다음 시연 준비하기

앱과 서버를 종료하고 보존할 내용을 백업한 뒤 같은 서버에서 [reset.sql](reset.sql)을 전체 실행합니다. 한국 시간으로 실행한 날짜부터 3일치 회차가 생성됩니다. 매일 자동으로 갱신되지는 않습니다. 내부 번호와 예매번호는 실행할 때마다 달라질 수 있습니다.

`PROCEDURE cinema.reset_cinema_demo does not exist`가 뜨면 위의 첫 적용 절차를 진행하세요. 예전 `demo.sql`은 안내만 표시합니다.

## 결과 확인

다음 조회는 데이터를 변경하지 않습니다. 한국 시간 기준으로 오늘부터 사흘간 날짜별 20회차씩 표시되는지 확인하세요.

```sql
-- 한국 시간 기준 오늘부터 사흘간 편성된 회차 수를 날짜별로 확인함
SELECT DATE(starts_at) AS 상영일, COUNT(*) AS 회차
FROM cinema.screenings
WHERE removed_at IS NULL
  AND starts_at >= DATE(UTC_TIMESTAMP() + INTERVAL 9 HOUR)
  AND starts_at < DATE(UTC_TIMESTAMP() + INTERVAL 9 HOUR) + INTERVAL 3 DAY
GROUP BY DATE(starts_at)
ORDER BY 상영일;
```

일반 로그인은 `mina@demo.test`, `jake@demo.test`, 관리자 로그인은 `admin@demo.test`를 사용합니다. 앱 비밀번호는 팀에서 별도로 공유한 값을 사용합니다.

| 확인 항목 | 새 설치 또는 초기화 직후 |
| --- | --- |
| 영화와 상영관 | 상영작 10편, 종영작 3편, 4개 관에 각각 48석 |
| 관리자 통계 | 누적 관객 214명, 확정 149건·348명, 취소 22건 |
| 관리자 예매 현황 | 내일 1관 듄 19시, 확정 6명·잔여 42석 |
| 동시 좌석 선택 | 내일 2관 라라랜드 23시, 두 고객이 각각 A1·A2와 A1·A3 선택. 두 명 심야 할인가 21,600원 |
| 편성 및 종영 | 내일 2관 폴2 12시를 13시로 이동하거나 최종면접의 종영일 변경 |
