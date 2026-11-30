# 로컬 회원가입·로그인 실행 가이드

MySQL이 설치된 Windows PC에서 영화 예매 앱을 처음 실행하는 방법이다. MySQL에 회원 테이블을 만들고 Eclipse에서 서버에 접속 정보를 넣으면, Swing 화면에서 만든 회원을 MySQL에서 확인할 수 있다.

## 1. Eclipse 프로젝트와 MySQL 연결 확인

1. PR을 검토할 때는 `backend` 브랜치의 코드를 사용한다. 머지 이후에는 최신 `main`을 작업 브랜치에 반영한다.
2. Eclipse에서 기존 `cinema` 프로젝트를 연다. 아직 가져오지 않았다면 **File → Import… → Maven → Existing Maven Projects**에서 저장소 안의 `cinema` 폴더를 지정하고 **Finish**를 누른다. 프로젝트에 사용할 Java 버전은 JDK 21이다. [Eclipse 프로젝트 설정](eclipse-setup.md)
3. MySQL Workbench에서 기존 로컬 관리자 연결을 연다. 새 연결이 필요하면 **MySQL Connections** 옆 `+`를 눌러 **Hostname**에 `127.0.0.1`, **Port**에 `3306`, **Username**에 `root`를 입력한다. **Test Connection**을 누르고 MySQL 설치 때 설정한 관리자 비밀번호를 입력한다.

연결이 실패하면 Windows에서 **Win + R → `services.msc`**를 열어 MySQL 서비스가 실행 중인지 확인한다. 설치할 때 다른 포트를 지정했다면 Workbench와 아래 서버 설정에 그 포트를 사용한다.

## 2. 데이터베이스, 접속 계정, 회원 테이블 만들기

Workbench에서 **관리자 계정으로 접속한 상태**로 새 SQL 탭을 연다. 아래 SQL을 붙여넣고, `여기에_내_로컬_비밀번호`를 MySQL 앱 계정에 사용할 비밀번호로 바꾼다. 내용을 모두 선택하고 번개 버튼을 눌러 실행한다.

```sql
CREATE DATABASE IF NOT EXISTS cinema CHARACTER SET utf8mb4;

CREATE USER IF NOT EXISTS 'cinema_app'@'127.0.0.1'
    IDENTIFIED BY '여기에_내_로컬_비밀번호';

GRANT SELECT, INSERT, UPDATE, DELETE
    ON cinema.* TO 'cinema_app'@'127.0.0.1';

USE cinema;

CREATE TABLE IF NOT EXISTS members (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(50) NOT NULL,
    password_salt VARBINARY(16) NOT NULL,
    password_hash VARBINARY(32) NOT NULL,
    password_iterations INT UNSIGNED NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_members_email UNIQUE (email)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
```

- 왼쪽 **Schemas**를 새로고침한 뒤 **cinema → Tables → members**가 보이는지 확인한다. 회원 테이블 생성문은 저장소에도 있다. [members.sql](../cinema/db/members.sql)
- `cinema_app`은 Java 서버가 MySQL에 접속할 때 쓰는 계정이다. 이미 이 계정을 만들었다면 위 명령을 다시 실행해도 기존 비밀번호가 유지되므로, 다음 단계에서는 기존 비밀번호를 사용한다.

## 3. Eclipse에서 ServerMain에 DB 접속 정보 넣기

1. **Run → Run Configurations… → Java Application**에서 기존 `ServerMain`을 선택한다. 설정이 없다면 **Java Application**을 더블클릭해 만든다.
2. **Main** 탭에서 **Project**는 `cinema`, **Main class**는 `cinema.server.ServerMain`으로 지정한다.
3. **Environment → New…**에서 아래 항목을 하나씩 추가한다.

   | Name | Value |
   | --- | --- |
   | `CINEMA_DB_URL` | `jdbc:mysql://127.0.0.1:3306/cinema` |
   | `CINEMA_DB_USER` | `cinema_app` |
   | `CINEMA_DB_PASSWORD` | 2단계에서 `cinema_app`에 설정한 MySQL 비밀번호 |

4. **Common** 탭의 **Save as**를 **Local file**로 두고 **Apply**를 누른다. 이전에 실행한 `ServerMain`이 있으면 종료한 뒤 방금 설정한 실행 항목에서 **Run**을 누른다. 비밀번호는 각자의 실행 설정에 저장한다.

Eclipse는 실행 항목마다 환경 변수를 읽는다. `DbCheck`에 이미 DB 접속 정보를 넣었어도 `ServerMain`에 같은 세 값을 추가해야 한다.

## 4. 회원가입, 로그인, DB 저장 확인

1. 서버 콘솔에서 `인증 서버 실행 중 · 127.0.0.1:5100`을 확인한다. 이 메시지가 보이면 서버가 앱의 연결을 받을 준비가 된 상태다.
2. Eclipse의 **cinema → src/main/java → cinema.client → ClientMain.java**에서 **Run As → Java Application**을 선택한다.
3. 가입 화면에서 새 이메일, 표시 이름, 12자 이상 비밀번호를 입력해 가입한다. 이 비밀번호는 영화 예매 앱에 로그인할 때 쓴다. 가입이 끝나면 같은 이메일과 비밀번호로 로그인한다.
4. Workbench에서 아래 SQL을 실행한다. 결과에 방금 가입한 이메일과 이름이 보이면 MySQL 저장까지 확인한 것이다.

```sql
SELECT id, email, display_name
FROM cinema.members
ORDER BY id DESC
LIMIT 5;
```

## 실행이 안 될 때

| 증상 | 확인할 곳 |
| --- | --- |
| `환경 변수 CINEMA_DB_URL을 설정해 주세요` | `ServerMain`의 **Environment**에 세 값이 있는지 확인하고 서버를 재실행한다. |
| MySQL에서 `Access denied`가 표시됨 | Workbench의 관리자 연결에는 `root` 비밀번호를, `ServerMain`에는 `cinema_app` 비밀번호를 입력했는지 확인한다. |
| MySQL에서 `Communications link failure`가 표시됨 | Windows의 MySQL 서비스가 실행 중인지, 포트가 서버의 DB 접속 주소와 같은지 확인한다. |
| `Address already in use: bind` | Eclipse에서 **Window → Show View → Other… → Debug → Debug**를 열고, 실행 중인 이전 `ServerMain`을 우클릭해 **Terminate**한 뒤 다시 실행한다. |
| 가입 화면에 `서버에 연결할 수 없어요`가 표시됨 | `ServerMain`이 실행 중인지 확인한다. 앱이 접속하는 Java 서버 포트는 `5100`이다. |
