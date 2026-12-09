# SeatHoldDao로 결제 전 좌석 임시 확보 이해하기

사용자가 A1과 A2를 고르고 결제로 이동하려는데, 그사이 다른 사람이 A2를 잡았다고 해 봅시다. 서버는 **A2가 충돌했다고 알려주고, A1도 이 사용자에게 잡아두지 않습니다.** 두 자리가 모두 가능할 때만 한꺼번에 확보하고 결제 화면으로 넘길 확보 번호를 돌려줍니다. 이 DB 작업을 맡는 클래스가 `SeatHoldDao`입니다. [SeatHoldDao.java](../../../cinema/src/main/java/cinema/server/booking/SeatHoldDao.java)

## 1. 먼저 로직 이해하기

### 좌석을 고르는 순간과 확보하는 순간

좌석 선택 화면에서 빈자리로 보였더라도, 결제로 넘어가기 전까지 다른 사람이 먼저 잡을 수 있습니다. 서버는 결제 진입 요청을 받으면 **해당 회차의 최신 좌석 상태**를 확인합니다. 한 자리라도 막혀 있다면 그 요청 전체를 실패시키고, 어떤 자리에서 충돌했는지 응답에 담습니다.

| 요청 당시 A1 | 요청 당시 A2 | 서버 결과 |
| --- | --- | --- |
| 비어 있음 | 비어 있음 | 두 자리를 확보하고 확보 번호 하나를 반환합니다. |
| 비어 있음 | 다른 예매에서 확정됨 | 요청 전체가 실패합니다. 충돌 목록에 A2가 들어갑니다. |
| 비어 있음 | 다른 사용자가 임시 확보 중이며 아직 유효함 | 요청 전체가 실패합니다. 충돌 목록에 A2가 들어갑니다. |
| 비어 있음 | 예전 임시 확보가 만료됨 | 다른 충돌이 없다면 만료 기록을 정리하고 두 자리를 새로 확보합니다. |

### 확보 한 건과 좌석 두 칸은 어디에 저장되나요?

아래 ID는 설명용 예시입니다. 회원 7번이 회차 801의 A1·A2를 잡았고, 두 좌석의 DB 번호가 11·12라고 가정합니다.

| 테이블 | 저장 예시 | 무엇을 알려주나요? |
| --- | --- | --- |
| `seat_holds` | 확보 번호 `501`, 회원 `7`, 회차 `801`, 선택 좌석 키 `11,12`, 최초 만료 시각 | 누가 어떤 결제 시도에서 어떤 좌석 묶음을 잡았는지 알려줍니다. |
| `seat_claims` | 회차 `801`의 좌석 `11`과 `12`에 각각 `HELD`, 확보 번호 `501`, 만료 시각 | 특정 회차에서 각 자리가 점유 중인지 알려줍니다. |

`attemptId`는 요청을 보내는 쪽이 만든 **결제 시도 번호**이고, `holdId`는 DB가 성공한 확보에 붙인 **확보 번호**입니다. 같은 시도를 재전송하면 같은 회원·시도 번호를 찾아 처음 받은 확보 번호와 만료 시각을 돌려줍니다. 좌석 ID를 정렬해 비교하므로 `[11, 12]`와 `[12, 11]`은 같은 선택입니다. [seat_holds.sql](../../../cinema/db/seat_holds.sql)

### 동시에 요청이 들어오면

같은 회차에서 두 사람이 A2를 동시에 요청하면, 한 요청이 먼저 **회차 행을 잠그고** 좌석을 확인합니다. 두 번째 요청은 첫 번째 작업이 끝날 때까지 기다려요. 첫 번째 요청이 확보를 저장하고 끝나면 두 번째 요청은 A2가 점유된 상태를 읽습니다.

한 요청의 DB 작업은 **트랜잭션**이라는 한 묶음으로 처리합니다. 저장을 모두 마치면 `commit()`으로 확정합니다. 실패하거나 예외가 발생하면 `rollback()`으로 **그 요청 안에서 했던 변경만** 되돌립니다. 예를 들어 A1을 이미 저장했는데 A2 저장 중 오류가 나면, A1과 확보 기록도 함께 되돌아갑니다. [Java와 MySQL 연결 기초](java-jdbc-basics.md) · [SeatHoldDao.java](../../../cinema/src/main/java/cinema/server/booking/SeatHoldDao.java)

## 2. 요청부터 응답까지 플로우차트

```mermaid
flowchart TD
    subgraph request["요청 처리 · 입력과 로그인 확인"]
        A["HOLD_SEATS · 토큰, 시도 번호, 회차, 인원, 좌석 ID"] --> B["SeatHoldRequestHandler.holdSeats()"]
        B -->|유효한 요청과 회원 번호 전달| C
        B -->|형식 오류 또는 유효한 세션 없음| H
    end
    subgraph db["SeatHoldDao · 잠금과 DB 트랜잭션"]
        C["hold() · DB 연결 열기, 자동 커밋 끄기"] --> D["holdWithinTransaction() · 회원과 회차 잠금, 회차 상태 확인"]
        D -->|회차가 열려 있음| E{"같은 회원과 시도 번호의 확보가 있나?"}
        D -->|회원 없음, 회차 없음·종영·마감| R
        E -->|있음| F["reuseHold() · 선택과 만료 확인"]
        E -->|없음| G["countSeats() → findConflicts()"]
        F -->|같은 선택이고 유효함| K
        F -->|선택이 달라졌거나 최초 확보 만료| R
        G -->|다른 관의 좌석 또는 점유 충돌| R
        G -->|모든 좌석 확보 가능| J["만료 점유 정리 → 확보 기록과 좌석별 점유 저장"]
        J -->|저장 성공| K["commit() · 확보 번호와 만료 시각"]
        J -->|저장 예외| R["rollback() · 실패 결과 또는 예외 전달"]
    end
    K --> H["BookingProtocol.writeSeatHoldResult() · 응답 쓰기"]
    R --> H
```

`SeatHoldRequestHandler`가 토큰으로 신원을 확인하고, DAO에는 토큰 대신 확인된 `memberId`를 넘깁니다. DAO가 DB 예외를 다시 던지면 처리기가 `SERVER_ERROR` 응답으로 바꿉니다. 그림은 구현된 서버 소켓 경로를 기준으로 했습니다. 이 서버 경로와 SQL 마이그레이션은 사용자 요청에 따라 Codex가 작성했습니다. [ServerMain.java](../../../cinema/src/main/java/cinema/server/ServerMain.java) · [SeatHoldRequestHandler.java](../../../cinema/src/main/java/cinema/server/booking/SeatHoldRequestHandler.java) · [BookingProtocol.java](../../../cinema/src/main/java/cinema/protocol/BookingProtocol.java)

## 3. 코드와 함수 읽는 순서

### 3-1. `hold()` · 어디까지 한 묶음인지 정함

`hold()`는 **확정과 취소를 책임지는 바깥 함수**입니다. `setAutoCommit(false)`로 여러 SQL을 하나의 작업으로 묶고, 안쪽 함수가 성공 결과를 내면 확정합니다. 예상한 실패는 결과를 돌려주기 전에 롤백하고, SQL 예외도 롤백한 뒤 위로 전달합니다. `READ_COMMITTED`는 다른 요청이 커밋한 점유 상태를 이후 조회에서 읽는 데 사용합니다. 같은 회차의 요청을 순서대로 처리하는 부분은 `lockScreening()`의 잠금이 맡습니다.

```java
SeatHoldResult result = holdWithinTransaction(connection, memberId, request, holdSeconds);
boolean held = result.success();
if (held) {
    connection.commit();
} else {
    connection.rollback();
}
return result;
```

### 3-2. `holdWithinTransaction()` · 저장해도 되는 요청인지 판정함

| 코드 순서 | 함수 | 하는 일과 결과 |
| --- | --- | --- |
| 1 | `lockMember()` | 회원 행을 잠급니다. 같은 회원이 같은 시도 번호를 거의 동시에 두 번 보내도 순서대로 기존 기록을 확인합니다. 회원이 없으면 `SESSION_EXPIRED`를 반환합니다. |
| 2 | `lockScreening()`, `currentTimeForShowingMovie()` | 회차 행을 잠그고 나서 DB 현재 시각을 읽습니다. 없는 회차나 종영한 영화면 `SHOWTIME_NOT_FOUND`, 시작 시각에 도달했으면 `SHOWTIME_CLOSED`입니다. |
| 3 | `findPreviousHold()`, `reuseHold()` | `memberId + attemptId`로 기존 확보를 찾습니다. 회차·좌석·인원이 같고 아직 유효하면 최초 결과를 그대로 반환합니다. 선택이 달라지면 `INVALID_INPUT`, 원래 확보가 만료됐다면 `HOLD_EXPIRED`입니다. |
| 4 | `countSeats()` | 요청한 자리가 모두 해당 회차의 상영관 소속인지 숫자로 대조합니다. 다른 상영관 좌석이나 없는 번호가 섞이면 `INVALID_INPUT`입니다. |
| 5 | `findConflicts()` | 해당 회차와 요청 좌석으로 범위를 좁히고, 확정된 자리나 아직 유효한 점유를 찾습니다. 충돌 목록에 하나라도 있으면 저장 단계에 들어가기 전에 `SEAT_CONFLICT`로 끝납니다. |

`placeholders()`는 좌석 두 개를 조회한다면 SQL에 `?, ?`를 만들고, `bindSeatIds()`는 각 자리에 실제 좌석 ID를 넣습니다. `findConflicts()`에서 쓰는 조건은 다음과 같습니다. 확보 기록의 만료 시각이 DB 현재 시각과 **같아지는 순간**부터 임시 점유는 충돌 대상에서 빠집니다. [SeatHoldDao.java](../../../cinema/src/main/java/cinema/server/booking/SeatHoldDao.java)

```sql
WHERE screening_id = ? AND (claim_state = 'CONFIRMED' OR expires_at > ?)
AND seat_id IN (...)
```

### 3-3. 충돌이 없으면 어떤 SQL이 실행되나요?

1. **`deleteExpiredClaims()`**는 다시 확보할 자리의 만료된 `HELD` 기록만 삭제합니다. 다른 회차나 확정된 좌석은 이 삭제 조건에 해당하지 않습니다.
2. **`insertHold()`**는 묶음 기록 한 건을 저장하고 DB가 발급한 `holdId`를 읽습니다. 기본 만료 시각은 DB 현재 시각에 300초를 더한 값입니다. 상영이 그보다 먼저 시작하면 상영 시작 시각을 만료로 써요.
3. **`insertClaims()`**는 선택한 자리를 각각 `HELD`로 저장합니다. 각 좌석 행에 같은 `holdId`와 만료 시각을 담습니다.
4. **`hold()`**가 앞선 작업 전체를 커밋합니다. 그래서 두 번째 자리에서 문제가 생겨도 첫 번째 자리만 남지 않습니다. [SeatHoldDao.java](../../../cinema/src/main/java/cinema/server/booking/SeatHoldDao.java)

## 4. 이해 확인

- **A1은 빈자리, A2는 점유 중인 경우** · `findConflicts()`에서 A2를 찾고 그 요청의 두 자리 모두 확보에 실패합니다.
- **응답이 끊겨 같은 시도 번호를 다시 보낸 경우** · 같은 선택이고 아직 유효하면 최초 확보 번호와 만료 시각을 받습니다. 새 확보 행은 생기지 않습니다.
- **만료 이후 다시 확보하는 경우** · 같은 시도를 재전송하면 `HOLD_EXPIRED`를 받습니다. 새 시도에서 두 자리가 여전히 가능하면 새 확보 번호가 생성됩니다.

구현 당시 별도 MySQL과 소켓 서버에서 동시 충돌, 만료 후 재확보, 두 번째 좌석 저장 실패 시 롤백을 확인했습니다. 이 문서는 현재 로컬 코드의 호출 순서와 구현 당시 검증 결과를 기준으로 작성했습니다.
