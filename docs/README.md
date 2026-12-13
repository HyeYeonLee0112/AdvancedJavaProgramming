# 영화 예매 개발 문서

개발 기준은 [현재 PRD v1.3](prd/PRD-v1.3.md)에서 확인합니다.

## PRD 버전 이력

| 버전 | 변경 일자 | 변경 내용 |
| --- | --- | --- |
| [v1.3](prd/PRD-v1.3.md) | 2026-12-12 | MVP 3 관리자 기능, 상영관별 48석, 최신 예매·전체 취소 규칙 반영 |
| [v1.2](prd/PRD-v1.2.md) | 2026-12-02 | 담당자를 역할명으로 표기하고 작성자란의 개인 이름 제거 |
| [v1.1](prd/PRD-v1.1.md) | 2026-12-02 | 영화 상세 동시 조회 병합, 결제 좌석 임시 확보와 만료 |
| [v1.0](prd/PRD-v1.0.md) | 2026-12-02 | 노션에서 연결한 기존 PRD 보존 |

요구사항이 바뀔 때마다 직전 버전을 복사해 `docs/prd/PRD-v버전.md`에 새 전체본을 작성하고 이전 파일을 보존합니다. 각 파일 상단에 버전, 변경 일자, 변경 내용, 작성자, 작성 시간(KST)을 적고 이 표와 현재 버전 링크를 갱신합니다.

## 개발 문서

| 문서 | 내용 |
| --- | --- |
| [프로젝트 구성](architecture.md) | Swing 화면, Java 소켓 서버, MySQL이 맡는 역할과 예매 처리 규칙 |
| [서버 아키텍처 설계 지침](server/architecture-guidelines.md) | 계층별 책임, 트랜잭션 처리, 서비스 생성자 주입, 신규 기능 구현 예시와 리뷰 체크리스트 |
| [데이터베이스 설계서](database/design.md) | 현재 MySQL의 ERD·필드·제약 조건과 MVP 3 변경 설계 |
| [관리자 예매 현황·통계 API](api/admin-reports.md) | 서버 없이 회차별 좌석과 영화별 통계를 조회하는 예제, 화면별 연결 위치와 오류 처리 |
| [개발 순서와 이슈](roadmap.md) | 프론트와 백엔드·서버의 MVP 1·2 작업, 화면과 서버의 연결 항목, 통합 확인 기준 |

개발 진행 항목은 이슈에서 확인합니다. [열린 이슈](https://github.com/HyeYeonLee0112/AdvancedJavaProgramming/issues?q=is%3Aissue%20is%3Aopen)

## 서버 설계 결정 기록(ADR)

| 결정일 | 결정 | 선택한 이유 |
| --- | --- | --- |
| 2026-12-12 | [ADR 0001 · 화면에 보낼 응답 DTO는 서비스에서 만든다](server/decisions/0001-response-dto-in-service.md) | 예매 직후와 재조회 시 같은 코드로 표를 구성합니다. |
| 2026-12-12 | [ADR 0002 · 좌석과 예매의 트랜잭션 처리를 한곳에서 관리한다](server/decisions/0002-transaction-manager.md) | 네 작업의 성공 조건을 구분하면서 DB 저장과 복구 절차를 통일합니다. |
| 2026-12-12 | [ADR 0003 · ServerMain에서 서비스를 만들고 생성자로 전달한다](server/decisions/0003-service-constructor-injection.md) | 로그인 상태를 공유하는 기능과 예매에 필요한 서비스를 한곳에서 확인합니다. |
| 2026-12-12 | [ADR 0004 · 업무 규칙과 처리 순서를 서비스 계층으로 분리한다](server/decisions/0004-service-layer.md) | 소켓 입출력, 업무 판단, DB 실행을 구분해 오류가 발생했을 때 먼저 확인할 위치를 정합니다. |
