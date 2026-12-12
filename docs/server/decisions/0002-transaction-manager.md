# ADR 0002 · 좌석과 예매의 트랜잭션 처리를 한곳에서 관리한다

| 항목 | 내용 |
| --- | --- |
| 결정일 | 2026-12-12 |
| 상태 | 채택 · 구현 및 통합 검사 완료 |
| 적용 범위 | 좌석 임시 확보·해제, 예매 확정·취소 |
| 변경 전 기준 | `backend`의 `daff471` |

**서비스가 업무의 성공 여부를 결정하고, `TransactionManager`가 그 결과에 따라 DB 변경을 한꺼번에 저장하거나 되돌린다.** 이렇게 함께 처리해야 하는 변경 묶음을 트랜잭션이라고 한다.

## 왜 이 결정을 내렸나

A1과 A2를 함께 예매한 회원이 취소를 요청했다. 서버가 예매 상태를 취소로 바꾼 뒤 두 좌석의 점유를 해제하려는데, DB에서 실제로 지운 점유는 한 건뿐이었다고 가정하자.

두 SQL 문은 모두 실행에 성공할 수 있다. 그래도 두 좌석을 모두 해제한다는 조건을 충족하지 못했다. 이때는 **예외가 발생하지 않아도** 방금 바꾼 예매 상태와 삭제한 점유를 함께 되돌려야 한다. 이 작업 전에 이미 없었던 점유까지 새로 만들지는 않는다.

기존 코드도 이 경우를 처리했다. 다만 두 서비스의 네 메서드가 연결 설정부터 저장과 복구까지 같은 절차를 반복했다. 한 곳에서만 예외 처리를 수정하거나 성공 조건을 잘못 복사하면 작업별 동작이 달라질 수 있었다.

## 어떤 방식을 검토했나

| 방식 | 장점 | 고려한 점 |
| --- | --- | --- |
| 각 서비스에서 직접 처리 | 업무와 저장 순서를 한 메서드에서 볼 수 있다. | 연결 설정이나 복구 방식을 바꿀 때 네 곳을 함께 검토해야 한다. |
| 예외가 없으면 항상 저장 | 호출 코드가 짧다. | 일부 좌석만 해제한 뒤 실패 응답을 반환하는 경우에도 변경이 저장된다. |
| 실행할 작업과 성공 판정 함수를 함께 전달 | 서비스에서 호출 한 번으로 처리할 수 있다. | 업무가 실행되는 시점과 어떤 값으로 성공을 판정하는지 한눈에 읽기 어렵다. |
| **서비스가 업무를 직접 실행한 뒤 성공 여부를 전달** | 업무 실행, 결과 확인, 저장·복구 순서를 위에서 아래로 읽을 수 있다. | 서비스가 정상적인 처리 경로에서 `finish`를 호출해야 한다. 호출을 빠뜨리면 변경을 되돌린다. |

## 코드에서 무엇이 간단해졌나

**네 작업에서 반복하던 저장·복구 분기를 `TransactionManager.finish` 한 곳으로 모았다.** 이제 서비스에서는 각 작업을 성공으로 보는 조건만 확인하면 된다.

| 비교 항목 | 변경 전 | 변경 후 |
| --- | ---: | ---: |
| 격리 수준과 자동 저장을 설정하는 위치 | 4곳 | 1곳 |
| 성공 여부에 따라 저장과 복구를 선택하는 `if`문 | 4개 | 1개 |
| 두 서비스에서 예외를 잡아 직접 복구하는 코드 | 4곳 | 0곳 |
| 두 서비스의 코드 줄 수 | 521줄 | 476줄 |
| DB 공통 코드까지 포함한 줄 수 | 549줄 | 545줄 |

`daff471`과 이번 변경본의 `BookingService`, `SeatHoldService`를 비교했다. 마지막 행에는 기존 `DbConnection`과 새로 추가한 `TransactionManager`도 포함했다. 빈 줄과 주석만 있는 줄은 제외했다. 이 표는 중복과 분기 위치를 직접 센 결과다. 전체 코드가 4줄 줄어든 것보다 **같은 저장 규칙을 바꿀 때 확인할 곳이 네 곳에서 한 곳으로 줄었다**는 점이 중요하다.

### 1. 예매 확정에서 중첩된 예외 처리 줄이기

[BookingService.createBooking](../../../cinema/src/main/java/cinema/server/booking/BookingService.java)의 입력 검증 이후부터 결과 반환까지 비교했다. 두 코드에서 공통으로 남아 있는 바깥쪽 `catch`는 생략했다.

**변경 전 · 17줄** — 예매를 확정하는 메서드 안에서 연결 설정, 예매 실행, 성공 여부에 따른 저장과 예외 복구를 모두 따라가야 했다.

```java
try (Connection connection = DbConnection.open()) {
    connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
    connection.setAutoCommit(false);
    try {
        CreateBookingResult result = createWithinTransaction(connection, member.orElseThrow(), request);
        boolean saved = result.success();
        if (saved) {
            connection.commit();
        } else {
            connection.rollback();
        }
        return result;
    } catch (SQLException | RuntimeException error) {
        DbConnection.rollbackAfterFailure(connection, error);
        throw error;
    }
}
```

**변경 후 · 8줄** — 중첩된 `try`가 사라졌다. 예매 성공 여부를 `confirmed`에 담아 저장할지 결정한다.

```java
long memberId = member.orElseThrow();
try (TransactionManager transaction = TransactionManager.begin()) {
    Connection connection = transaction.connection();
    CreateBookingResult result = createWithinTransaction(connection, memberId, request);

    boolean confirmed = result.success();
    transaction.finish(confirmed);
    return result;
}
```

1. [TransactionManager.begin()](../../../cinema/src/main/java/cinema/server/db/TransactionManager.java)이 연결을 한 번 열고 격리 수준을 `READ_COMMITTED`로 설정한다. 자동 저장도 끈다.
2. `createWithinTransaction`이 같은 연결로 회원과 회차를 순서대로 잠그고 예매 정보와 좌석을 저장한다. 아직 변경을 확정하지 않은 상태다.
3. 서비스가 결과에서 예매 성공 여부를 읽어 `confirmed`에 담는다. `finish(confirmed)`는 참이면 `commit()`으로 저장하고 거짓이면 `rollback()`으로 되돌린다.
4. `try` 블록을 나가면 자바가 `close()`를 호출한다. 예외 등으로 작업을 끝내지 못했다면 변경을 되돌린 뒤 연결을 닫는다. 업무 예외에 이어 복구까지 실패하면 자바는 처음 예외를 유지하고 복구 오류를 그 예외에 첨부한다.

### 2. 좌석 해제에서 성공 조건만 남기기

[SeatHoldService.releaseSeatHold](../../../cinema/src/main/java/cinema/server/booking/SeatHoldService.java)는 오류 코드가 비어 있으면 성공이다. 이 규칙과 DB를 저장하는 절차가 어떻게 분리됐는지 비교할 수 있다.

**변경 전**에는 별도 메서드 `release`에서 오류 코드가 비어 있는지 확인한 뒤 직접 저장하거나 되돌렸다.

```java
boolean released = error.isEmpty();
if (released) {
    connection.commit();
} else {
    connection.rollback();
}
```

**변경 후**에는 `releaseSeatHold`에서 해제 결과를 바로 확인한다. 중간에 거치던 `release` 메서드도 없어졌다.

```java
boolean released = errorCode.isEmpty();
transaction.finish(released);
```

### 3. DB 설정을 바꿀 때 확인할 곳 줄이기

이전에는 아래 두 줄이 `hold`, `release`, `createBooking`, `cancelBooking`에 각각 있었다. 한 곳만 수정하면 같은 좌석을 다루는 네 작업이 서로 다른 설정으로 실행될 수 있었다.

```java
connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
connection.setAutoCommit(false);
```

현재 네 작업은 모두 `TransactionManager.begin()`에서 이 설정을 받는다. 공통 설정을 변경할 때 수정할 곳은 한 곳이고, 동시 좌석 확보와 예매 취소를 포함한 네 작업의 동작은 여전히 각각 검증해야 한다.

## 작업별 저장 조건

| 서비스 | 작업 | 저장 조건 |
| --- | --- | --- |
| [SeatHoldService](../../../cinema/src/main/java/cinema/server/booking/SeatHoldService.java) | 좌석 임시 확보 | `SeatHoldResult.success()`가 참 |
| SeatHoldService | 좌석 해제 | `Optional.isEmpty()`가 참. 오류 코드가 없다는 뜻이다. |
| BookingService | 예매 확정 | `CreateBookingResult.success()`가 참 |
| BookingService | 예매 취소 | `CancelBookingResult.success()`가 참 |

## 적용 범위와 한계

- 서비스는 기존처럼 권한과 업무 조건을 확인하고 응답을 만든다. DAO는 서비스가 전달한 연결로 SQL을 실행한다. 같은 작업의 일부를 다른 연결로 저장하면 함께 되돌릴 수 없다.
- 단순 조회와 회원·회차 잠금 순서는 그대로 유지했다. 새 작업에서도 함께 저장할 변경의 범위를 먼저 정한 뒤 공통 코드를 호출한다.
- 이 구조가 되돌릴 수 있는 범위는 같은 연결의 DB 변경이다. 현재 결제는 모의 승인이다. 향후 실제 결제사를 연동한다면 외부 승인 취소와 결과 확인은 별도로 설계해야 한다.

## 어떻게 검증했나

Java 21과 임시 MySQL의 `cinema_s7_test`에서 [BookingSocketCheck](../../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)를 실행했다.

| 검증 상황 | 확인한 결과 |
| --- | --- |
| 정상 예매와 해제 | 결제수단 4종의 예매가 저장되고 해제한 좌석을 다시 확보할 수 있었다. |
| 예외 없이 일부 좌석만 해제 | 예매는 기존 활성 상태로 돌아갔고, 취소 작업이 삭제했던 점유 한 건도 복구됐다. |
| 좌석 저장·해제 중 SQL 오류 | 확정에 실패한 예매는 남지 않았고 취소에 실패한 예매의 기존 상태와 점유가 유지됐다. |
| 업무 오류 후 복구까지 실패 | 검사 전용 연결을 닫아 복구 실패를 재현했다. 최초 예외가 유지되고 `getSuppressed()`에서 복구 오류를 확인했다. |
