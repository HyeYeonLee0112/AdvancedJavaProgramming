# ADR 0003 · ServerMain에서 서비스를 만들고 생성자로 전달한다

| 항목 | 내용 |
| --- | --- |
| 결정일 | 2026-12-12 |
| 상태 | 채택 · 구현 및 통합 검사 완료 |
| 적용 범위 | Java 소켓 서버의 서비스 6개와 요청 처리기 5개 |
| 변경 전 기준 | `backend`의 `b754942` |

**서버를 시작할 때 [ServerMain](../../../cinema/src/main/java/cinema/server/ServerMain.java)이 서비스를 만들고, 각 요청 처리기에 필요한 서비스를 생성자로 전달한다.** 객체가 사용할 다른 객체를 외부에서 만들어 생성자에 넘기는 방식을 **생성자 주입**이라고 한다. 의존성 주입(DI, Dependency Injection)의 한 방식이다.

## 왜 이 결정을 내렸나

“예매할 때 로그인한 회원을 누가 확인하고, 결제를 누가 승인할까?”라는 질문에 답하려면 이전에는 세 파일을 따라가야 했다.

1. `ServerMain`이 인증 서비스를 예매 요청 처리기에 넘겼다.
2. `BookingRequestHandler`가 그 인증 서비스로 예매 서비스를 만들었다.
3. `BookingService`가 기본 결제 서비스를 직접 만들었다.

영화 조회는 이미 서버에서 서비스를 받아 사용했고, 견적 조회는 요청 처리기가 서비스를 직접 만들었다. 기능마다 생성 위치가 달라서 어떤 객체를 공유하는지 확인하려면 각 클래스 안을 열어 봐야 했다.

## 예매 코드에서 무엇이 달라졌나

**변경 전**에는 요청 처리기의 생성자만 보면 인증 서비스가 필요하다는 사실만 드러났다. 실제로 예매 요청을 처리할 객체는 내부에서 만들었다.

```java
public BookingRequestHandler(AuthService authService) {
    this.service = new BookingService(authService);
}
```

**변경 후**에는 `ServerMain`에서 예매에 관련된 객체의 연결을 한 번에 확인할 수 있다. 아래는 관련 줄만 발췌했다.

```java
AuthService authService = new AuthService();
MockPaymentService paymentService = new MockPaymentService();

SeatHoldService seatHoldService = new SeatHoldService(authService);
BookingService bookingService = new BookingService(authService, paymentService);

AuthRequestHandler authHandler = new AuthRequestHandler(authService);
SeatHoldRequestHandler holdHandler = new SeatHoldRequestHandler(seatHoldService);
BookingRequestHandler bookingHandler = new BookingRequestHandler(bookingService);
```

[BookingRequestHandler](../../../cinema/src/main/java/cinema/server/booking/BookingRequestHandler.java)는 전달받은 예매 서비스로 요청을 처리한다.

```java
public BookingRequestHandler(BookingService service) {
    this.service = service;
}
```

## 이 프로젝트에서 얻은 장점

### 1. 로그인 상태를 공유하는지 한 곳에서 확인할 수 있다

[AuthService](../../../cinema/src/main/java/cinema/server/auth/AuthService.java)는 객체마다 로그인 기록을 보관하는 `SessionStore`를 갖는다. 예매 전용으로 `AuthService`를 새로 만들면 로그인할 때 발급한 토큰을 그 저장소에서 찾을 수 없다.

기존 서버도 로그인 상태를 올바르게 공유했다. 이번에는 로그인, 좌석 확보, 예매에 **같은 `authService` 변수를 전달하는 세 줄**을 한 파일에 모았다. 새 기능을 추가할 때도 같은 인증 서비스를 사용하는지 바로 검토할 수 있다. 영화 조회 역시 하나의 `MovieService`가 가진 상세 캐시를 계속 공유한다.

### 2. 결제 설정이 바뀌어도 요청 처리기를 수정할 일이 줄어든다

예를 들어 예매 서비스를 만들 때 결제 설정을 하나 더 받아야 한다면, 이전에는 예매 서비스의 생성자를 호출하는 요청 처리기도 확인해야 했다. 이제 예매 서비스가 요구하는 값과 서버 시작 시 전달하는 값을 맞추면 된다. `BookingRequestHandler`는 계속 `BookingService` 하나만 받는다.

### 3. 결제 거절 조건을 요청 처리기까지 전달할 수 있다

[BookingSocketCheck.checkDeclineAndRetry](../../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)는 다음과 같이 모의 승인을 거절하는 서비스를 만들어 예매 로직을 검사한다.

```java
var decliningService = new BookingService(localAuth, new MockPaymentService(false));
```

이 서비스 단위 검사는 변경 전에도 가능했다. 이번에 달라진 점은 **이미 준비한 예매 서비스를 요청 처리기에도 그대로 전달할 수 있다는 것**이다. 같은 패키지에서 소켓 입출력까지 검사하려면 다음과 같이 구성할 수 있다.

```java
var handler = new BookingRequestHandler(decliningService);
```

마지막 줄은 추가 검사에 사용할 수 있는 예시다. 현재 거절 검사는 `decliningService.createBooking(...)`을 직접 호출한다.

## 어떤 방식을 검토했나

| 방식 | 장점 | 비용 |
| --- | --- | --- |
| 각 요청 처리기가 서비스를 직접 생성 | 새 기능을 한 파일에서 연결하기 쉽다. | 서비스가 필요로 하는 다른 객체까지 요청 처리기가 알아야 한다. |
| **서버 시작 시 생성자로 전달** | 공유할 객체와 기능별 연결을 함께 검토할 수 있다. | 서비스가 늘어나면 `ServerMain`의 생성 코드가 길어진다. |
| 별도 DI 프레임워크로 생성과 연결을 자동화 | 객체가 많아지면 직접 작성하는 연결 코드를 줄일 수 있다. | 서비스 6개를 연결하기 위해 추가 라이브러리와 설정 방식을 관리해야 한다. |

## 적용 범위와 한계

- 인증·영화·견적·좌석 확보·예매 요청 처리기는 각각 담당 서비스를 받는다. 모의 결제 서비스는 예매 서비스에만 전달한다.
- 서비스 생성 위치를 통일했다. 서비스 내부에서만 쓰는 DAO와 요금 계산기, 요청마다 여닫는 DB 연결은 각자의 기존 위치에서 관리한다.
- 현재 예매 서비스는 구체 클래스인 `MockPaymentService`를 받는다. 승인 여부를 바꿀 수 있지만 실제 결제사로 교체하려면 결제 인터페이스와 승인 실패 처리 등을 별도로 설계해야 한다.

## 어떻게 검증했나

| 확인 항목 | 결과 |
| --- | --- |
| 서비스 생성 위치 | 서버 실행 코드에서 `new …Service(...)`가 있는 파일이 7개에서 `ServerMain.java` 한 개로 줄었다. 테스트에서 별도로 생성하는 객체는 집계에서 제외했다. |
| 로그인과 예매 연결 | [소켓·MySQL 통합 검사](../../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)에서 로그인 후 좌석 확보·예매, 로그아웃 후 접근 차단, 취소와 재시도를 확인했다. |
| 결제 거절 | 서비스 직접 호출 검사에서 승인이 거절되면 예매가 저장되지 않고 두 좌석의 임시 확보가 유지됐다. |
| 영화 상세 캐시 | [영화 서비스 검사](../../../cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java)에서 같은 영화의 동시 조회를 한 번으로 합치고 만료·실패 후 다시 조회하는 동작을 확인했다. |
