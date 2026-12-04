# 코드 가이드

서버(`apps/api`) 코드를 어디에, 어떤 모양으로 쓰는지 정한다. 구조를 정한 결정은 [ADR-0002](adr/0002-module-structure.md), MVP 클래스 구성은 [기능 MVP 설계](03-mvp-design.md)에 있다.

- **1장의 규칙은 예외 없이 지킨다.** 지킬 수 없는 상황이 오면 코드를 쓰기 전에 규칙을 바꿀지 먼저 논의한다.
- **모호하면 2장의 판단 기준을 따른다.**
- **2장에도 없으면** [Kotlin Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html)와 [Spring Boot Reference](https://docs.spring.io/spring-boot/reference/)를 따르고, 내린 판단을 2장에 한 줄로 추가한다.

## 1. 규칙

### 1.1 패키지와 의존 방향

```
com.whik
├── presentation.<도메인>     Controller, 요청·응답 DTO
├── application.<도메인>      유스케이스 서비스, Command·Result
├── domain.<도메인>           엔티티, 값 객체, enum, 도메인 서비스, 저장소 인터페이스
├── infrastructure.<도메인>   저장소 구현, 외부 연동 구현
└── support.<용도>            설정, 공통 예외, 전역 예외 처리, 웹 공통
```

```mermaid
flowchart LR
    P[presentation] --> A[application]
    A --> D[domain]
    I[infrastructure] --> D
    P & A & D & I --> S[support]
```

| 레이어 | import 해도 되는 것 | import 하면 안 되는 것 |
|---|---|---|
| presentation | application, support | domain, infrastructure |
| application | domain, support | presentation, infrastructure |
| domain | support, `jakarta.persistence` | presentation, application, infrastructure, Spring Data |
| infrastructure | domain, support | presentation, application |
| support | (없음) | presentation, application, domain, infrastructure |

화살표에 없는 방향은 전부 금지다. 같은 레이어 안에서 도메인 패키지끼리 참조하는 것은 2장 기준을 따른다.

### 1.2 레이어별 규칙

**presentation**
- 컨트롤러는 application 서비스만 호출한다.
- 요청은 `XxxRequest`로 받아 서비스 입력으로 바꾸고, 서비스 결과(`XxxResult`)를 `XxxResponse`로 바꿔 응답한다.
- 엔티티, 저장소, 도메인 값 객체를 쓰지 않는다.

**application**
- `@Transactional`은 application 서비스에만 붙인다. 읽기 전용 메서드는 `@Transactional(readOnly = true)`.
- 서비스는 엔티티를 반환하지 않는다. `XxxResult`(data class)로 바꿔서 반환한다.
  - 이유: `open-in-view: false`라서 트랜잭션 밖에서 지연 로딩하면 예외가 난다. 엔티티가 presentation까지 새지 않게 막는다.
- 입력은 기본 타입 몇 개, 또는 많으면 `XxxCommand`(data class)로 받는다.
- 저장소는 domain의 인터페이스로만 쓴다. `XxxJpaRepository`를 직접 주입하지 않는다.
- application 서비스끼리 서로 호출하지 않는다.

**domain**
- 엔티티의 상태는 엔티티 메서드로만 바꾼다. 프로퍼티는 `private set`이나 `val`로 막고, 외부에서 직접 대입하지 않는다.
- 엔티티는 `data class`로 만들지 않는다. JPA 프록시, `equals`/`hashCode`와 충돌한다. 값 객체(`@Embeddable`)와 DTO는 `data class`를 쓸 수 있다.
- 다른 도메인의 엔티티는 객체가 아니라 ID(`deviceId: Long`)로 참조한다.
- 저장소는 도메인이 필요로 하는 메서드만 선언한 인터페이스로 둔다.
- 도메인 서비스는 상태 없는 `object`로 만들고 Spring 빈으로 등록하지 않는다 (예: `FareCalculator.calculate(...)`).
- Spring 어노테이션(`@Component`, `@Transactional` 등)을 쓰지 않는다. 허용하는 건 JPA 어노테이션뿐이다.

**infrastructure**
- 저장소 하나에 `XxxJpaRepository`(Spring Data 인터페이스)와 `XxxRepositoryAdapter`(`@Repository`, 도메인 인터페이스 구현)를 둔다.
- Spring Data 타입(`Page`, `Pageable`, `Specification` 등)은 어댑터 밖으로 내보내지 않는다.

**support**
- `@Configuration` 클래스는 `support.config`에만 둔다.
- 비즈니스 예외는 `support.error`의 `WhikException(ErrorCode)` 하나로 던진다. 예외를 HTTP 상태로 바꾸는 일은 `support.web`의 전역 예외 처리기에서만 한다.
- 도메인 개념(기기, 대여, 위치 등)은 support에 두지 않는다.

### 1.3 공통

- **금액**은 `Long`(원 단위)이다. `Double`/`Float`로 금액을 계산하지 않는다.
- **시간**은 `Instant`로 다루고 주입받은 `Clock`에서 얻는다. `Instant.now()`를 직접 호출하지 않는다 (테스트에서 시간을 고정하려고).
- **이름**

| 종류 | 이름 | 위치 |
|---|---|---|
| 컨트롤러 | `XxxController` | presentation |
| 요청·응답 | `XxxRequest`, `XxxResponse` | presentation |
| 유스케이스 | `XxxService` | application |
| 서비스 입력·출력 | `XxxCommand`, `XxxResult` | application |
| 저장소 인터페이스 | `XxxRepository` | domain |
| Spring Data | `XxxJpaRepository` | infrastructure |
| 저장소 구현 | `XxxRepositoryAdapter` | infrastructure |
| 설정 | `XxxConfig` | support.config |

- **테스트**는 같은 패키지 경로의 `src/test`에 둔다. domain은 Spring 없이 단위 테스트, 저장소·API는 Testcontainers 통합 테스트.

## 2. 모호할 때 판단 기준

| 상황 | 결정 | 이유 |
|---|---|---|
| 여러 도메인이 쓰는 값 객체 (예: `GeoPoint`) | 처음 정의한 도메인 패키지에 두고 다른 도메인이 import한다. 세 도메인 이상이 쓰면 `domain.common`으로 옮긴다 | 도메인 개념이라 support에 둘 수 없다. 공용 패키지를 일찍 만들면 아무거나 모이는 곳이 된다 |
| 한 유스케이스가 여러 도메인을 바꿈 (대여 시 기기 상태 변경) | 주가 되는 도메인의 application 서비스가 다른 도메인의 **저장소 인터페이스**를 직접 쓴다 (`RentalService`가 `DeviceRepository` 사용) | 서비스끼리 호출하면 순환이 생기고 트랜잭션 경계가 흐려진다 |
| 여러 엔티티에 걸친 계산 | domain의 도메인 서비스(`object`) | 엔티티 하나의 책임이 아니고, application에 두면 규칙이 흩어진다 |
| 입력 검증 | 형식(필수값, 범위, 길이)은 `XxxRequest`에서 Bean Validation으로. 비즈니스 규칙(대여 가능 상태 등)은 domain에서 | 형식 오류는 서비스까지 올 필요가 없다. 규칙은 어느 입구로 들어와도 지켜져야 한다 |
| 조회 전용 쿼리 (주변 조회 등) | 도메인 저장소 인터페이스에 메서드로 둔다 | 조회가 복잡해져 별도 구조가 필요해지면 그때 비교해서 정한다 |
| 상수·유틸 함수 | 한 도메인에서만 쓰면 그 도메인 패키지. 여러 레이어가 쓰는 기술적 유틸(시간 변환 등)은 `support` | support는 도메인을 모르는 것만 |
| 요청 헤더로 받는 회원 ID | `support.web`의 인자 리졸버로 꺼내 컨트롤러 파라미터로 받는다 | 인증을 붙일 때 이 한 곳만 바꾸면 된다 |
| DTO 변환 함수 위치 | 변환 대상 DTO 쪽의 companion `from(...)` 또는 확장 함수. Response는 Result에서, Result는 엔티티에서 만든다 | 변환 방향이 의존 방향과 같아진다 |
