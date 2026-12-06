# 코드 가이드

서버(`apps/api`) 코드를 어디에, 어떤 모양으로 쓰는지 정한다. 구조를 정한 결정은 [ADR-0002](adr/0002-module-structure.md), MVP 클래스 구성은 [기능 MVP 설계](03-mvp-design.md)에 있다.

- **1장의 규칙은 예외 없이 지킨다.** 지킬 수 없는 상황이 오면 코드를 쓰기 전에 규칙을 바꿀지 먼저 논의한다.
- **모호하면 2장의 판단 기준을 따른다.**
- **2장에도 없으면** [Kotlin Coding Conventions](https://kotlinlang.org/docs/coding-conventions.html)와 [Spring Boot Reference](https://docs.spring.io/spring-boot/reference/)를 따르고, 내린 판단을 2장에 한 줄로 추가한다.

## 1. 규칙

### 1.0 어느 레이어도 뚱뚱해지지 않는다 (가장 중요)

레이어드 구조가 무너지는 가장 흔한 모습은 한 레이어에 로직이 몰리는 것이다. 보통은 서비스가 엔티티 상태를 꺼내 if로 판단하고 계산까지 하면서 커지고, 엔티티는 getter만 남는다. 각 레이어는 아래 "하는 일"만 한다. 신호가 보이면 "옮길 곳"으로 옮긴다.

| 레이어 | 하는 일 (이것만) | 뚱뚱해지는 신호 | 옮길 곳 |
|---|---|---|---|
| presentation | 요청 받기, 형식 검증, 서비스 **한 번** 호출, 응답 변환 | if·계산이 있다, 서비스를 두 개 이상 호출한다 | application / domain |
| application | 읽기 → 도메인에 시키기 → 저장 → 이벤트 발행 → 결과 변환 | 엔티티 상태로 분기한다(`if (device.status == ...)`), 금액·시간을 계산한다, 다른 도메인의 규칙을 판단한다 | 엔티티 메서드 / 도메인 정책 `object` |
| domain | 규칙과 상태 변경 | 엔티티가 저장소·외부 호출을 필요로 한다, 엔티티 하나가 다른 도메인 규칙까지 안다 | 로딩은 application으로, 여러 도메인을 보는 규칙은 정책 `object`로 |
| infrastructure | 저장·외부 연동의 기술 세부 | 상태 검사, 금액 계산 같은 비즈니스 판단이 있다 | domain |
| support | 기술 공통 | 도메인 개념, 특정 기능 전용 코드가 들어온다 | 해당 레이어 |

크기 기준 (넘으면 위 표의 신호부터 확인하고 나눈다):

- 컨트롤러 메서드: 서비스 호출 한 번과 변환만.
- application 서비스 메서드: 읽기 → 도메인 호출 → 저장 → 변환. 15줄 안팎. 더 길면 규칙이 새어 나온 것인지 먼저 본다.
- application 서비스 클래스: 공개 메서드 5개 이하. 넘거나 유스케이스 성격이 다르면 유스케이스 단위로 나눈다 (예: `RentService`, `ReturnService`).
- 도메인 엔티티: 자기 상태에 대한 규칙만. 다른 도메인 데이터가 필요한 판단은 정책 `object`로 뺀다 (예: `RentalEligibilityPolicy`).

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
- 요청은 `XxxRequest.동작`(예: `DeviceRequest.Register`)으로 받아 서비스 입력으로 바꾸고, 서비스 결과(`XxxResult.이름`)를 `XxxResponse.이름`으로 바꿔 응답한다.
- 엔티티, 저장소, 도메인 값 객체를 쓰지 않는다.

**application**
- `@Transactional`은 application 서비스에만 붙인다. 읽기 전용 메서드는 `@Transactional(readOnly = true)`.
- 서비스는 엔티티를 반환하지 않는다. `XxxResult.이름`(nested data class)으로 바꿔서 반환한다.
  - 이유: `open-in-view: false`라서 트랜잭션 밖에서 지연 로딩하면 예외가 난다. 엔티티가 presentation까지 새지 않게 막는다.
- 입력은 기본 타입 몇 개, 또는 많으면 `XxxCommand.동작`(nested data class)으로 받는다.
- 저장소는 domain의 인터페이스로만 쓴다. `XxxJpaRepository`를 직접 주입하지 않는다.
- application 서비스끼리 서로 호출하지 않는다. 다른 도메인의 후속 처리는 도메인 이벤트로 잇는다 (2장).
- **외부 시스템(PG, 본인확인기관 등) 호출은 DB 트랜잭션 밖에서 한다.** 트랜잭션 안에서 호출하면 외부가 느릴 때 커넥션을 붙잡고, 롤백돼도 외부 처리는 되돌아가지 않는다. "저장(트랜잭션) → 외부 호출 → 결과 저장(트랜잭션)"으로 나눈다.

**domain**
- 엔티티의 상태는 엔티티 메서드로만 바꾼다. 프로퍼티는 `private set`이나 `val`로 막고, 외부에서 직접 대입하지 않는다.
- 엔티티는 `data class`로 만들지 않는다. JPA 프록시, `equals`/`hashCode`와 충돌한다. 값 객체(`@Embeddable`)와 DTO는 `data class`를 쓸 수 있다.
- 다른 도메인의 엔티티는 객체가 아니라 ID(`deviceId: Long`)로 참조한다.
- 저장소와 외부 기관(PG, 본인확인 등)은 도메인이 필요로 하는 메서드만 선언한 인터페이스(포트)로 둔다.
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
| 컨트롤러 | `XxxController` (경로는 `/api/v1/...`) | presentation |
| API 문서 인터페이스 | `XxxApiSpec` (컨트롤러가 구현) | presentation |
| 요청·응답 | `XxxRequest.동작`, `XxxResponse.이름` (도메인 패키지마다 컨테이너 하나, 예: `MemberRequest.Join`, `MemberResponse.Detail`) | presentation |
| 유스케이스 | `XxxService` | application |
| 서비스 입력·출력 | `XxxCommand.동작`, `XxxResult.이름` (도메인 패키지마다 컨테이너 하나, 예: `DeviceCommand.Register`, `DeviceResult.Nearby`) | application |
| 저장소 인터페이스 | `XxxRepository` | domain |
| Spring Data | `XxxJpaRepository` | infrastructure |
| 저장소 구현 | `XxxRepositoryAdapter` | infrastructure |
| 설정 | `XxxConfig` | support.config |

- **테스트**는 같은 패키지 경로의 `src/test`에 둔다. domain은 Spring 없이 단위 테스트, 저장소·API는 Testcontainers 통합 테스트.

### 1.4 개인정보와 결제정보

- [기능 MVP 설계 4장의 데이터 분류표](03-mvp-design.md#4-데이터-분류와-보관)가 기준이다. **새 개인정보 필드는 코드보다 분류표에 먼저 추가한다.**
- 주민등록번호, 카드번호, CVC, 카드 유효기간은 받지도 저장하지도 않는다. 카드는 PG 결제창이 받고 서버는 빌링키만 받는다.
- 분류표에서 암호화 대상인 필드는 DB에 평문으로 저장하지 않는다. 값으로 찾아야 하면 블라인드 인덱스(해시) 컬럼을 따로 두고 그걸로 찾는다.
- 개인정보는 로그, 예외 메시지, `toString()`에 남기지 않는다. 개인정보를 담는 값 객체와 DTO는 `toString()`이 마스킹 값을 돌려주게 한다 (`data class`의 기본 `toString()`은 모든 필드를 출력한다).
- 응답에는 분류표의 "응답·화면" 열대로 마스킹한 값만 내보낸다.
- 결제는 `orderId`(멱등 키)를 먼저 저장한 뒤 PG를 호출한다. 응답이 없으면 다시 승인하지 않고 `orderId`로 조회해 상태를 맞춘다.
- 금액이 걸린 상태 변경(승인, 취소)은 엔티티 메서드로만 하고, 취소 금액이 남은 금액을 넘지 않는지 엔티티가 검사한다.

## 2. 모호할 때 판단 기준

| 상황 | 결정 | 이유 |
|---|---|---|
| 파일 구성 | **top-level 타입 하나에 파일 하나.** 엔티티·enum·저장소 인터페이스·포트·이벤트·정책·예외·`XxxJpaRepository`·`XxxRepositoryAdapter`·컨버터는 각자 파일에 둔다. 한 파일에 여러 타입을 둘 수 있는 것은 VO(함께 쓰는 값 객체 묶음), DTO, 테스트 코드뿐이다. Command·Result·Request·Response는 도메인 패키지마다 접미사별 컨테이너 `class XxxCommand private constructor()` 하나에 nested `data class`로 모으고, 안쪽 이름은 짧게 쓴다(`DeviceCommand.Register`, `DeviceResult.Nearby`). 바깥 이름과 겹치는 도메인 타입이 있으면 다른 이름을 쓴다(`MemberResult.Card`: 엔티티 `PaymentMethod`와 겹치지 않게). 외부 API 요청·응답(PG DTO)과 도메인 포트의 요청·응답 타입은 외부 모양을 따르므로 컨테이너로 묶지 않는다 | 파일 이름으로 타입을 찾을 수 있고, 한 파일이 커지거나 책임이 섞이는 것을 막는다 (사용자 결정, 2026-12-05) |
| 여러 도메인이 쓰는 값 객체 (예: `GeoPoint`) | 처음 정의한 도메인 패키지에 두고 다른 도메인이 import한다. 세 도메인 이상이 쓰면 `domain.common`으로 옮긴다 | 도메인 개념이라 support에 둘 수 없다. 공용 패키지를 일찍 만들면 아무거나 모이는 곳이 된다 |
| 한 유스케이스가 여러 도메인을 바꿈 (대여 시 기기 상태 변경) | 주가 되는 도메인의 application 서비스가 다른 도메인의 **저장소 인터페이스**를 직접 쓴다 (`RentalService`가 `DeviceRepository` 사용) | 서비스끼리 호출하면 순환이 생기고 트랜잭션 경계가 흐려진다 |
| 여러 엔티티에 걸친 계산 | domain의 도메인 서비스(`object`) | 엔티티 하나의 책임이 아니고, application에 두면 규칙이 흩어진다 |
| 입력 검증 | 형식(필수값, 범위, 길이)은 `XxxRequest.동작`에서 Bean Validation으로. 비즈니스 규칙(대여 가능 상태 등)은 domain에서 | 형식 오류는 서비스까지 올 필요가 없다. 규칙은 어느 입구로 들어와도 지켜져야 한다 |
| 도메인에서 규칙 위반을 알리는 방법 | 사용자 입력에서 올 수 있는 위반(감속 구역에 제한 속도 없음 등)은 `WhikException(ErrorCode)`로 던진다. `require`·`check`는 앞 단계가 이미 막아서 일어나면 안 되는 상황(프로그래밍 오류)에만 쓴다 | 전역 예외 처리기는 `IllegalArgumentException`을 처리하지 않아 `require` 위반은 500이 된다 (지오펜스 구현 때 겪음) |
| 조회 전용 쿼리 (주변 조회 등) | 도메인 저장소 인터페이스에 메서드로 둔다 | 조회가 복잡해져 별도 구조가 필요해지면 그때 비교해서 정한다 |
| 상수·유틸 함수 | 한 도메인에서만 쓰면 그 도메인 패키지. 여러 레이어가 쓰는 기술적 유틸(시간 변환 등)은 `support` | support는 도메인을 모르는 것만 |
| 요청 헤더로 받는 회원 ID | `support.web`의 인자 리졸버로 꺼내 컨트롤러 파라미터로 받는다 | 인증을 붙일 때 이 한 곳만 바꾸면 된다 |
| 다른 도메인의 후속 처리 (반납 후 결제) | 도메인 이벤트로 잇는다. 이벤트 클래스는 발행하는 도메인의 domain 패키지(`domain.rental.RentalEnded`), 발행은 application 서비스가 하고, 처리기는 처리하는 도메인의 application 패키지(`application.payment.RentalPaymentHandler`)에 둔다. 커밋 후 실행·유실 대비 방식은 구현할 때 비교해서 정한다 | 서비스끼리 직접 호출하면 한쪽이 다른 쪽 일까지 알게 되어 뚱뚱해진다 |
| 이벤트 처리기가 하는 일 | 컨트롤러와 같은 "입구"로 본다. 같은 도메인의 서비스 메서드 **한 번** 호출만 한다 | 처리기에 로직이 쌓이면 또 하나의 뚱뚱한 서비스가 된다 |
| 여러 도메인 데이터를 보는 규칙 (대여 자격: 회원·면허·결제수단·미납) | domain의 정책 `object`가 판단한다. application은 필요한 엔티티를 읽어 인자로 넘기기만 한다. 정책은 다른 도메인 타입을 인자로 받아도 되지만, 엔티티 필드로는 ID만 둔다 | 판단을 application에 두면 서비스가 뚱뚱해지고 규칙이 흩어진다 |
| 외부 기관 연동 (PG, 본인확인, 면허 확인) | domain에 포트 인터페이스(`PaymentGateway`), infrastructure에 구현(`FakePaymentGateway`, 실제 클라이언트). 외부 응답 DTO는 infrastructure 밖으로 내보내지 않고 도메인 타입으로 바꾼다 | 외부 형식이 바뀌어도 도메인이 깨지지 않는다 |
| Feign 클라이언트 전용 설정 (인증 헤더, 오류 변환) | 클라이언트 옆(`infrastructure.payment.toss.TossPaymentsFeignConfig`)에 두고 **`@Configuration`을 붙이지 않는다**. `@FeignClient(configuration = ...)`로만 연결한다 | `@Configuration`을 붙이면 컴포넌트 스캔에 걸려 모든 Feign 클라이언트에 적용된다. 그래서 support.config 규칙의 예외가 아니라 애초에 설정 클래스가 아니다 |
| 외부 연동 설정값 (`@ConfigurationProperties`) | 쓰는 쪽인 infrastructure에 두고, `support.config`에서 `@ConfigurationPropertiesScan("com.whik.infrastructure")`처럼 **문자열 패키지**로 등록한다 | support가 infrastructure 클래스를 import하지 않게 한다 |
| 비밀 값 (PG 시크릿 키, MID) | 저장소에 두지 않는다. `application.yml`에는 `${환경변수:}` 자리만 두고, 설정 클래스의 `toString()`은 가린다 | 커밋된 키는 지워도 이력에 남는다 |
| 암복호화·해시 유틸 | `support.crypto`에 둔다. 방식(컨버터/명시적 호출 등)은 구현할 때 비교해서 정한다 | 도메인 개념을 모르는 기술 기능이다 |
| 도메인 enum을 presentation에서 써야 할 때 (약관 종류, 상태) | 요청·응답에서는 문자열로 주고받는다. 문자열 → 도메인 enum 변환은 application(또는 enum의 companion 파서)이 하고, 모르는 값은 `INVALID_REQUEST` | presentation은 domain을 import하지 않는다 (1.1) |
| 엔티티 프로퍼티의 setter | `private set` 대신 `protected set` | kotlin-allopen이 엔티티를 open으로 만들어 open 프로퍼티에는 private setter를 둘 수 없다. 외부 대입을 막는 목적은 같다 |
| 외부 호출이 있는 유스케이스의 트랜잭션 | 메서드에 `@Transactional`을 붙이지 않고 `support.tx.TransactionRunner`로 "저장 → 외부 호출 → 결과 저장"을 구간별로 나눈다. 트랜잭션 밖에서 읽은 엔티티는 준영속이라, 바꾸기 전에 다음 구간에서 다시 읽는다 | `@Transactional`은 메서드 전체를 한 트랜잭션으로 묶어 외부 호출까지 안에 넣는다 (1.2) |
| 서비스가 여러 저장소를 읽어 도메인 계산에 넘기는 준비가 길어질 때, 또는 두 서비스가 같은 읽기를 할 때 | application 안에 보조 컴포넌트(`@Component`, 이름은 하는 일: `FareSettlement`, `RentalEligibilityReader`)로 뺀다. 트랜잭션은 부르는 서비스의 것을 따르고, 규칙·계산은 도메인에 둔다. 보조 컴포넌트는 서비스를 부르지 않는다 | 서비스의 의존성이 10개 가까이 늘고 메서드가 길어지는 것을 막는다. 유스케이스 서비스끼리 부르지 않는 규칙(1.2)은 그대로 지킨다 |
| 두 서비스가 같은 "외부 호출 → 결과 저장"을 할 때 (망취소: 승인 응답과 대사 조회) | 보조 컴포넌트(`NetCancelSender`)로 뺀다. 외부 호출은 트랜잭션 밖이어야 하므로 위 행의 예외로, 이 컴포넌트는 **트랜잭션 밖에서 부르고** 결과 저장 구간만 `TransactionRunner`로 직접 연다. 보낼 준비(요청 기록)는 부르는 서비스가 자기 트랜잭션에서 해 둔다 | 부르는 쪽 트랜잭션에 합류하면 외부 호출이 트랜잭션 안에 들어간다 (1.2). 준비를 서비스 트랜잭션에 두면 상태 변경과 요청 기록이 함께 커밋된다 (2026-12-06, 결제 정방향 복구 구현 때 추가) |
| 외부 결과를 상태로 기록하는 엔티티 (결제) | 엔티티가 "보낼 준비"(`beginXxx`)로 요청과 기록을 만들어 돌려주고, 결과를 `applyXxxResult(결과)`로 받아 직접 판단한다 | 서비스에 `when (결과)` 분기가 쌓이지 않는다 |
| API 경로와 버전 | 모든 API는 `/api/v1/<자원>`. 각 컨트롤러의 `@RequestMapping`에 전체 경로를 그대로 쓴다 (전역 prefix 설정을 쓰지 않는다). 호환이 깨지는 변경은 `/api/v2` 컨트롤러를 따로 둔다 | 코드에서 경로를 검색하면 바로 찾을 수 있다 |
| API 문서(Swagger) 어노테이션 위치 | 컨트롤러마다 `XxxApiSpec` 인터페이스를 두고 springdoc 어노테이션(`@Tag`, `@Operation`, `@ApiResponse`, `@ParameterObject`)은 **인터페이스에만** 둔다. Spring MVC 어노테이션(매핑, `@RequestBody`, `@Valid`, `@PathVariable`, `@CurrentMemberId`)은 **컨트롤러 구현에만** 둔다. 오류 응답의 스키마(ErrorResponse)와 `X-Member-Id` 헤더는 `support.config.OpenApiConfig`가 공통으로 붙이므로 인터페이스에는 상태 코드와 오류 코드 설명만 쓴다 | 컨트롤러가 문서 어노테이션으로 길어지지 않는다 |
| 쿼리 파라미터 검증 | 파라미터에 제약(`@Min` 등)을 직접 달지 않고 `XxxRequest.동작` 객체로 받아 `@Valid @ModelAttribute`로 검증한다 | 구현 메서드가 인터페이스에 없는 파라미터 제약을 추가하면 Bean Validation 규칙 위반(HV000151)이 된다 (명세 근거, 이 프로젝트에서 재현하지는 않음). 제약을 인터페이스에 두면 문서 인터페이스에 검증 규칙이 섞인다 |
| DTO 변환 함수 위치 | 변환 대상 DTO 쪽의 companion `from(...)` 또는 확장 함수. Response는 Result에서, Result는 엔티티에서 만든다 | 변환 방향이 의존 방향과 같아진다 |
