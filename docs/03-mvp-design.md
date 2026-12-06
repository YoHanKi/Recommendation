# 기능 MVP 설계 (Phase 2)

- 상태: 구현됨 (설계 리뷰 대기). 구현하며 바뀐 점은 각 절과 [study-log Phase 2](study-log.md#phase-2)에 표시
- 날짜: 2026-12-04 (구현 반영 2026-12-05)
- 관련: [ADR-0002 코드 구조](adr/0002-module-structure.md), [코드 가이드](CODE_GUIDE.md), [문제 정의서](01-problem-definition.md), [서비스 기획서](service/service-overview.md)

## 1. 범위

**대여 한 사이클(가입 → 본인인증·면허 확인 → 카드 등록 → 대여 → 반납 → 결제)이 DB(PostgreSQL + Spring Data JPA)만으로 정확하게 돈다.** 회원·결제 데이터는 실무 수준으로 다룬다. 실제 운영 서비스가 지켜야 하는 개인정보 암호화, 카드정보 비저장, 거래기록 보관, 결제 멱등성을 설계에 넣는다. 성능은 아직 신경 쓰지 않는다.

| 포함 | 제외 (MVP 이후) |
|---|---|
| 회원 가입, 약관 동의 이력 | 기기 잠금 해제·잠금 명령 |
| 본인인증 (CI·이름·생년월일·휴대폰), 만 나이 확인 | 지오펜스 (감속, 주차 금지) |
| 운전면허 등록·진위 확인 | 운영 작업, 할인 상품·쿠폰 |
| 카드 등록 (PG 빌링키), 삭제 | 로그인·토큰 인증 (요청 헤더로 회원 ID를 받는다) |
| 기기 등록, 주변 기기 조회, 위치·상태 보고 수신 | 관리자 개인정보 열람 접속기록 |
| 대여, 반납, 요금 계산 | |
| 결제 승인, 실패·미납 처리, 재결제, 취소(환불) | |

외부 기관은 domain에 포트 인터페이스를 두고 infrastructure에 구현한다.

- **PG**: **토스페이먼츠와 이지페이(KICC) 두 곳의 테스트 환경**과 실제로 연동한다 ([ADR-0003](adr/0003-pg-integration.md)). 돈은 나가지 않는다. HTTP 클라이언트는 OpenFeign, 장애 차단은 Resilience4j 서킷 브레이커다. 자동 테스트는 WireMock으로 PG 응답(성공, 거절, 타임아웃, 5xx, 응답 위변조)을 흉내 내고, 실제 테스트 환경 호출은 키가 있을 때만 돈다 (`PgSandboxTest`).
- **본인확인기관, 운전면허 진위확인**: 계약이 필요해서, 같은 데이터 형태를 돌려주는 가짜 구현만 둔다.

### API

| 메서드 | 경로 | 하는 일 | 호출자 |
|---|---|---|---|
| POST | `/api/v1/members` | 가입 (본인인증 결과 토큰 + 약관 동의) | 이용자 앱 |
| GET | `/api/v1/members/me` | 내 정보 (마스킹 값) | 이용자 앱 |
| POST | `/api/v1/members/me/license` | 운전면허 등록·진위 확인 | 이용자 앱 |
| POST | `/api/v1/members/me/payment-methods/registrations` | 카드 등록 시작: 등록 시도(`registrationId`)를 만들고 사용할 PG와 등록창 정보(토스: `customerKey`, 이지페이: 등록창 URL)를 준다 | 이용자 앱 |
| POST | `/api/v1/members/me/payment-methods` | 카드 등록 완료: `registrationId` + PG 인증 결과(토스 `authKey`, 이지페이 `authorizationId`)로 빌링키 발급 | 이용자 앱 |
| DELETE | `/api/v1/members/me/payment-methods/{id}` | 카드 삭제 | 이용자 앱 |
| POST | `/api/v1/devices` | 기기 등록 | 관리자 |
| GET | `/api/v1/devices/nearby?lat=&lng=&radius=` | 반경 안 대여 가능 기기 | 이용자 앱 |
| POST | `/api/v1/devices/{id}/reports` | 위치·배터리 보고 | 기기(시뮬레이터) |
| POST | `/api/v1/rentals` | 대여 시작 (자격 확인 포함) | 이용자 앱 |
| POST | `/api/v1/rentals/{id}/return` | 반납 + 요금 확정 (결제는 이어서 비동기) | 이용자 앱 |
| GET | `/api/v1/rentals/{id}` | 대여 내역 (요금 항목, 결제 상태) | 이용자 앱 |
| POST | `/api/v1/payments/{id}/retry` | 미납 재결제 | 이용자 앱 |
| POST | `/api/v1/payments/{id}/cancel` | 결제 취소(전액·부분) | 관리자 |

## 2. 레이어와 패키지

모듈 하나(`apps/api`) 안에서 레이어를 최상위 패키지로 나누고, 그 아래를 도메인으로 나눈다. 여러 레이어가 함께 쓰는 것과 설정은 `support`에 둔다. 규칙 전체와 모호할 때의 판단 기준은 [코드 가이드](CODE_GUIDE.md)를 따른다. **가장 중요한 규칙은 어느 레이어도 뚱뚱해지지 않는 것이다** (코드 가이드 1.0).

```mermaid
flowchart LR
    P[presentation] --> A[application]
    A --> D[domain]
    I[infrastructure] --> D
    P & A & D & I --> S[support]
```

| 레이어 | 하는 일 (이것만) |
|---|---|
| presentation | 요청 받기, 형식 검증, 서비스 한 번 호출, 응답 변환 |
| application | 읽기 → 도메인에 시키기 → 저장 → 이벤트 발행 → 결과 변환. 트랜잭션 경계 |
| domain | 규칙과 상태 변경. 엔티티 메서드, 정책 `object`, 외부 기관·저장소 포트 |
| infrastructure | 저장과 외부 연동의 기술 세부 (Spring Data JPA, PG·본인확인 클라이언트) |
| support | 설정, 공통 예외, 전역 예외 처리, 웹 공통 |

### 저장소와 외부 기관: 도메인 포트 + 인프라 어댑터

```kotlin
// domain: 도메인이 필요로 하는 연산만 선언
interface DeviceRepository {
    fun save(device: Device): Device
    fun findById(id: Long): Device?
    fun findRentableNear(center: GeoPoint, radiusMeters: Int): List<Device>
}
interface PaymentGateway {
    fun approve(request: ApprovalRequest): ApprovalResult
}

// infrastructure: 기술로 구현
interface DeviceJpaRepository : JpaRepository<Device, Long>
class DeviceRepositoryAdapter(private val jpa: DeviceJpaRepository) : DeviceRepository
class TossPaymentsGateway : PaymentGateway
class EasyPayGateway : PaymentGateway
```

**이 방식을 고른 이유**: 주변 조회를 다른 저장소로 바꿔 비교하거나, PG를 하나 더 붙일 때 `infrastructure`의 구현만 추가하면 된다. PG 두 곳이 같은 포트를 구현하므로, 포트가 특정 PG에 치우쳐 있으면 두 번째 구현에서 바로 드러난다.

**대가**: 저장소마다 어댑터 클래스가 하나씩 생긴다.

## 3. 도메인 모델

### 3.1 기기·대여·요금·위치

```mermaid
classDiagram
    direction LR

    namespace device {
        class Device {
            <<Entity>>
            -Long id
            -String serialNumber
            -DeviceStatus status
            -GeoPoint position
            -Int batteryLevel
            -Instant lastReportedAt
            +isRentable() Boolean
            +startRental()
            +endRental(position)
            +applyReport(position, batteryLevel, reportedAt)
        }
        class DeviceStatus {
            <<enumeration>>
            AVAILABLE
            IN_USE
            LOW_BATTERY
            MAINTENANCE
            LOST
        }
        class GeoPoint {
            <<Embeddable>>
            -Double latitude
            -Double longitude
            +distanceMetersTo(other) Double
        }
    }

    namespace rental {
        class Rental {
            <<Entity>>
            -Long id
            -Long memberId
            -Long deviceId
            -Long farePolicyId
            -RentalStatus status
            -Instant startedAt
            -Instant endedAt
            -GeoPoint startPosition
            -GeoPoint endPosition
            -Fare fare
            +end(endedAt, position, fare)
            +markPaid()
            +markPaymentFailed()
        }
        class RentalStatus {
            <<enumeration>>
            ACTIVE
            ENDED
            PAID
            PAYMENT_FAILED
        }
        class RentalEligibilityPolicy {
            <<object>>
            +check(member, identity, license, paymentMethod, hasUnpaid, now)
        }
        class RentalEnded {
            <<DomainEvent>>
            -Long rentalId
            -Long memberId
            -Long amount
        }
    }

    namespace pricing {
        class FarePolicy {
            <<Entity>>
            -Long id
            -Long unlockFee
            -Long perMinuteFee
            -Int nightSurchargePercent
            -Instant effectiveFrom
        }
        class Fare {
            <<Embeddable>>
            -Long unlockFee
            -Long rideFee
            -Long nightSurcharge
            -Long total
        }
        class FareCalculator {
            <<object>>
            +calculate(policy, startedAt, endedAt) Fare
        }
    }

    namespace telemetry {
        class LocationReport {
            <<Entity>>
            -Long id
            -Long deviceId
            -GeoPoint position
            -Int batteryLevel
            -Instant reportedAt
            -Instant receivedAt
        }
    }

    Device --> DeviceStatus
    Device *-- GeoPoint
    Rental --> RentalStatus
    Rental *-- Fare
    Rental ..> Device : deviceId
    Rental ..> FarePolicy : farePolicyId
    FareCalculator ..> FarePolicy : 읽음
    FareCalculator ..> Fare : 만듦
    LocationReport ..> Device : deviceId
```

### 3.2 회원·본인인증·면허·동의

```mermaid
classDiagram
    direction LR

    namespace member {
        class Member {
            <<Entity>>
            -Long id
            -String memberKey
            -MemberStatus status
            -Instant joinedAt
            -Instant withdrawnAt
            +activate()
            +suspend(reason)
            +withdraw(at)
        }
        class MemberStatus {
            <<enumeration>>
            ACTIVE
            SUSPENDED
            WITHDRAWN
        }
        class TermsAgreement {
            <<Entity>>
            -Long id
            -Long memberId
            -TermsType termsType
            -String termsVersion
            -Instant agreedAt
            -Instant withdrawnAt
        }
        class TermsType {
            <<enumeration>>
            SERVICE
            PRIVACY_COLLECTION
            LOCATION_BASED_SERVICE
            UNIQUE_ID_PROCESSING
            MARKETING
        }
    }

    namespace identity {
        class IdentityVerification {
            <<Entity>>
            -Long id
            -Long memberId
            -ConnectingInfo ci
            -PersonName name
            -BirthDate birthDate
            -PhoneNumber phone
            -String provider
            -Instant verifiedAt
            +ageAt(date) Int
        }
        class DriverLicense {
            <<Entity>>
            -Long id
            -Long memberId
            -LicenseNumber licenseNumber
            -LicenseType licenseType
            -LicenseStatus status
            -Instant verifiedAt
            -Instant nextVerificationAt
            +isValidAt(at) Boolean
            +markVerified(at, next)
            +markInvalid(status)
        }
        class LicenseStatus {
            <<enumeration>>
            VERIFIED
            EXPIRED
            SUSPENDED_OR_REVOKED
            VERIFICATION_FAILED
        }
        class IdentityVerifier {
            <<port>>
            +verify(token) VerifiedIdentity
        }
        class LicenseVerifier {
            <<port>>
            +verify(name, birthDate, licenseNumber) LicenseCheckResult
        }
    }

    Member --> MemberStatus
    TermsAgreement --> TermsType
    TermsAgreement ..> Member : memberId
    IdentityVerification ..> Member : memberId
    DriverLicense ..> Member : memberId
    DriverLicense --> LicenseStatus
```

- `ConnectingInfo`, `PersonName`, `BirthDate`, `PhoneNumber`, `LicenseNumber`는 값 객체다. **암호화 대상**이며 `toString()`은 마스킹 값을 돌려준다. 어떻게 암호화해 저장할지는 7장의 결정 대기 항목이다.
- 주민등록번호는 받지 않는다. 사람을 구분할 때는 본인확인기관이 주는 CI(연계정보)를 쓴다. 같은 사람의 중복 가입은 CI의 블라인드 인덱스(HMAC) 컬럼에 unique 제약을 걸어 막는다.
- 성별, 주소처럼 서비스에 필요 없는 정보는 본인인증 결과에 있어도 저장하지 않는다 (최소 수집).

### 3.3 결제

```mermaid
classDiagram
    direction LR

    namespace payment {
        class PaymentMethod {
            <<Entity>>
            -Long id
            -Long memberId
            -PgProvider pgProvider
            -BillingKey billingKey
            -String pgCustomerKey
            -String cardCompany
            -String cardLast4
            -CardKind cardKind
            -PaymentMethodStatus status
            -Instant registeredAt
            +delete(at)
        }
        class Payment {
            <<Entity>>
            -Long id
            -String orderId
            -Long rentalId
            -Long memberId
            -Long paymentMethodId
            -PgProvider pgProvider
            -Long amount
            -Long balanceAmount
            -PaymentStatus status
            -String pgPaymentKey
            -Instant approvedAt
            +startApproval(idempotencyKey, at) PgTransaction
            +approve(pgPaymentKey, approvedAmount, at)
            +fail(code, message)
            +markUnknown()
            +cancel(amount, reason, idempotencyKey, at) PgTransaction
        }
        class PgTransaction {
            <<Entity>>
            -Long id
            -Long paymentId
            -PgTransactionType type
            -String idempotencyKey
            -Long amount
            -PgTransactionStatus status
            -String pgTransactionKey
            -String resultCode
            -String resultMessage
            -Instant requestedAt
            -Instant respondedAt
        }
        class PgProvider {
            <<enumeration>>
            TOSS_PAYMENTS
            EASYPAY
        }
        class PaymentStatus {
            <<enumeration>>
            READY
            IN_PROGRESS
            APPROVED
            FAILED
            UNKNOWN
            PARTIAL_CANCELED
            CANCELED
        }
        class PaymentGateway {
            <<port>>
            +provider PgProvider
            +startBillingKeyRegistration(request) RegistrationStart
            +issueBillingKey(request) BillingKeyResult
            +approve(request) PgResult
            +cancel(request) PgResult
            +inquire(request) PgResult
            +inquireCancel(request) PgResult
        }
        class PaymentGatewayResolver {
            <<port>>
            +resolve(provider) PaymentGateway
        }
    }

    Payment --> PaymentStatus
    Payment --> PgProvider
    PaymentMethod --> PgProvider
    Payment "1" *-- "1..*" PgTransaction : 승인·취소·망취소 요청 이력 (요청별 orderId·멱등 키)
    PaymentMethodRegistration ..> PaymentMethod : 완료 시 만듦
    Payment ..> PaymentMethod : paymentMethodId
    PaymentGatewayResolver ..> PaymentGateway
```

```mermaid
stateDiagram-v2
    [*] --> READY: 결제 생성 (orderId 발급)
    READY --> IN_PROGRESS: 승인 요청 기록 (PgTransaction)
    IN_PROGRESS --> APPROVED: 승인
    IN_PROGRESS --> FAILED: 거절 (한도, 정지 카드 등)
    IN_PROGRESS --> UNKNOWN: 응답 없음 (타임아웃)
    UNKNOWN --> APPROVED: 요청 키로 조회해 대사
    UNKNOWN --> FAILED: 조회 결과 미승인, 또는 승인됐지만 금액 불일치 → 망취소
    IN_PROGRESS --> FAILED: 승인됐지만 금액 불일치 → 망취소
    IN_PROGRESS --> APPROVED: 결과 반영 실패로 멈춘 결제를 대사로 확정
    APPROVED --> PARTIAL_CANCELED: 부분 취소
    APPROVED --> CANCELED: 전액 취소
    PARTIAL_CANCELED --> CANCELED: 남은 금액 취소
```

**카드 정보**

- 카드번호·CVC·유효기간은 서버가 받지 않는다. 이용자는 PG 등록창에 카드를 입력하고, 서버는 PG 인증 결과로 빌링키를 발급받아 저장한다. 서버가 보관하는 카드 정보는 카드사와 뒤 4자리뿐이다.
- 빌링키는 **발급한 PG에서만** 쓸 수 있다. 그래서 `PaymentMethod`와 `Payment`가 `pgProvider`를 들고, 결제는 그 카드를 등록한 PG로 보낸다 (`PaymentGatewayResolver`).
- 빌링키는 암호화 대상이다. 토스는 빌링키와 `customerKey`가 함께 있어야 결제되고, 이지페이는 빌링키(batchKey)만으로 결제된다. 이지페이 쪽이 유출 시 위험이 더 크다.
- 새 카드를 어느 PG로 등록할지는 설정값(기본 PG)으로 정한다.

**멱등성: 두 PG의 방식이 다르다**

| | 토스페이먼츠 | 이지페이 (KICC) |
|---|---|---|
| 멱등 키 | `Idempotency-Key` 헤더. 키 + API 키 + URL + 메서드가 같으면 같은 요청 | 본문의 `shopTransactionId`. 요청마다 고유, 당일 자정까지 유효. 재사용하면 중복 오류 |
| 응답이 없을 때 | `orderId`로 결제 조회 | `shopTransactionId` + 요청 날짜로 거래 조회 (어제·오늘만 조회 가능) |
| 승인 후 문제가 생기면 | 결제 취소 API | 망취소: 승인된 거래를 가맹점이 받아들일 수 없을 때 취소. KICC 문서는 금액 불일치와 DB 반영 실패를 예로 든다. **우리는 금액 불일치에만 쓴다** (아래 "승인 후 실패 처리") |
| 응답 위변조 확인 | (TLS + 시크릿 키 Basic 인증) | `msgAuthValue` = HMAC-SHA256(값\|값\|값, 시크릿 키)를 검증 |

두 방식을 모두 담으려고 **PG에 보내는 요청 하나하나를 `PgTransaction`으로 먼저 저장**한다. 요청마다 우리가 만든 멱등 키, 요청 시각, 결과 코드, PG 거래 키를 남긴다.
- 타임아웃이 나면 그 기록으로 조회해 상태를 맞춘다 (`UNKNOWN` 대사).
- 분쟁이 생기면 "언제 어떤 요청을 보냈고 무엇을 받았는지"를 그대로 보여줄 수 있다.
- `Payment.orderId`는 결제 한 건의 주문 번호(토스 `orderId`, 이지페이 `shopOrderNo`)다. `PgTransaction.idempotencyKey`는 요청 한 번의 키다.
- `rentalId`에 unique 제약을 건다. 대여 한 건에 결제 한 건이고, 재결제는 같은 `Payment`에 새 `PgTransaction`을 더하는 것이다.
- 결제·취소 기록은 탈퇴 후에도 5년 보관한다 (4장).

**승인 후 실패 처리: 정방향 복구와 역방향 보상** (사용자 결정, 2026-12-05)

트랜잭션을 나누면 앞 구간의 커밋과 PG 승인은 롤백되지 않는다. 승인 뒤에 문제가 생기면 "PG에 조회해 DB를 맞추는 것"(정방향)과 "PG 승인을 취소하는 것"(역방향, 망취소) 중 하나를 고른다. 대여 요금은 이미 끝난 이용의 대가라서 받아야 할 돈이다. 그래서 **기본은 정방향이고, 승인 결과를 믿을 수 없을 때만 역방향**이다.

| 상황 | 처리 | 이유 |
|---|---|---|
| 승인됐는데 결과 반영(트랜잭션 3)이 실패 | 정방향: 망취소하지 않고 로그만 남긴다. 결제는 `IN_PROGRESS`, 요청 기록은 `REQUESTED`로 남고, 대사 배치가 2분 뒤 원래 요청 키로 조회해 `APPROVED`로 확정 (`PaymentService.recordApproval`, `PaymentReconcileService.reconcileUnknown`) | 승인 자체는 정상이다. 취소하면 이용자에게 다시 청구해야 한다 |
| 승인 직후 서버가 죽음 | 위와 같음 | 실패 처리 코드가 실행되지 않으므로 대사 배치만 발견할 수 있다 |
| 승인 금액이 요청 금액과 다름 (승인 응답, 대사 조회 모두) | 역방향: `FAILED`로 두고 망취소. 두 경로 모두 결과 반영과 같은 트랜잭션에서 망취소 요청을 기록하고(`beginNetCancel`), 트랜잭션 밖에서 보낸다 (`NetCancelSender`) | 승인 결과를 받아들일 수 없다 |
| 응답 위변조 (이지페이 `msgAuthValue` 불일치) | `UNKNOWN`으로 두고 대사 조회로 확정 | 응답을 믿을 수 없을 뿐 승인 여부는 모른다. 조회 결과로 위 두 경우 중 하나가 된다 |
| 망취소가 실패 | 기록을 남기고 재시도 대상으로 둔다. **아직 미구현**: 지금은 `PgTransaction`(NET_CANCEL)에 결과를 남기고 로그로 수동 확인 | 보상 동작도 외부 호출이라 실패할 수 있다 |
| 취소(환불) 결과를 모름 (응답 시간 초과, 보내는 중 서버 종료) | 예약한 잔액을 유지하고, 대사 배치가 취소를 **다시 보내지 않고** PG 조회로 확정한다 (아래 표, `PaymentReconcileService.reconcileUnknownCancels`) | 되돌렸는데 PG에서는 취소됐다면 다음 취소가 같은 돈을 또 환불한다. 다시 보냈는데 첫 요청이 처리됐다면 이중 환불 위험이 있다 |

결과 모름 취소 대사 (`Payment.applyCancelInquiryResult`). 대상은 결과가 `UNKNOWN`인 취소와 기록 뒤 2분 넘게 `REQUESTED`인 취소다. "우리 잔액"은 이 취소의 예약이 이미 빠진 값이다.

| PG 조회 결과 | 판단 |
|---|---|
| 이 취소를 요청 키로 찾았고 금액이 같다 (이지페이) | 반영됨 → 취소 성공 확정 (`PARTIAL_CANCELED`/`CANCELED`, 요청 기록 `SUCCEEDED`) |
| PG 남은 금액 == 우리 잔액 (토스) | 반영됨 → 위와 같음 |
| PG 남은 금액 == 우리 잔액 + 이 취소 금액 (토스) | 반영 안 됨 → 예약을 되돌린다 (요청 기록 `DECLINED`, 코드 `CANCEL_NOT_REFLECTED`) |
| 그 밖의 금액, 결과 모르는 다른 취소가 함께 있음, 조회하는 사이 우리 잔액이 바뀜, 조회 실패 | 그대로 두고 다음 주기에 다시 조회. 요청 뒤 1일이 지나면 수동 확인 로그 |

- PG마다 알 수 있는 것이 다르다. 토스는 결제 조회(`GET /v1/payments/{paymentKey}`)의 `balanceAmount`만 쓴다. `cancels[]`에는 우리 요청과 맞춰 볼 값이 없다 (`transactionKey`는 토스가 발급, `cancelRequestId`는 비동기 결제 전용이라 빌링 결제는 null). 이지페이는 거래 상태 조회에 취소 요청의 `shopTransactionId`를 넣어 그 취소 거래를 찾는다. 이지페이 문서에 "거래 없음" 응답 코드가 없어서, 찾지 못한 것을 "취소되지 않음"의 근거로 쓰지 않는다 (이지페이의 반영 안 된 취소는 수동 확인으로 간다)
- 같은 멱등 키로 취소를 다시 보내 결과를 알아내지 않는다. 토스 문서는 "처리된 요청이면 첫 응답과 같은 응답"이라고만 하고, 첫 요청이 도착하지 않았다면 재전송이 실제 취소가 된다
- 예약이 걸린 동안 다른 취소가 성공해 `CANCELED`가 된 결제에서 예약을 되돌리면 `PARTIAL_CANCELED`로 고친다
- 실패한 단계의 기록(`IN_PROGRESS` 결제, `PgTransaction`)은 지우지 않는다. 조회·재시도·분쟁 대응의 근거다.
- 결과 반영이 일시적 DB 장애가 아니라 코드 결함으로 실패하면 대사도 계속 실패한다. 대사 실패가 반복되는 결제는 알림 대상이다 (TBD).

## 4. 데이터 분류와 보관

**이 표가 개인정보 필드의 기준이다.** 새 개인정보 필드는 코드보다 이 표에 먼저 추가한다 (코드 가이드 1.4).

| 데이터 | 위치 | 분류 | 저장 방식 | 응답·화면 | 보관·파기 |
|---|---|---|---|---|---|
| 주민등록번호 | - | 고유식별정보 | **수집하지 않음** | - | - |
| 카드번호, CVC, 유효기간 | - | 결제정보 | **받지 않음** (PG 결제창이 받음) | - | - |
| 운전면허번호 | `DriverLicense.licenseNumber` | 고유식별정보 | 암호화 (법정 의무) | 뒤 일부만 | 탈퇴 시 파기 |
| CI | `IdentityVerification.ci` | 개인식별정보 | 암호화 + 블라인드 인덱스 (중복 가입 확인) | 노출 안 함 | 탈퇴 시 파기. 재가입 제한용으로 블라인드 인덱스만 30일 보관 후 파기 (사용자 결정, 2026-12-05) |
| 이름 | `IdentityVerification.name` | 개인정보 | 암호화 (내부 정책) | `홍*동` | 탈퇴 시 파기 |
| 생년월일 | `IdentityVerification.birthDate` | 개인정보 | 암호화 (내부 정책) | 노출 안 함 (나이 판단에만 사용) | 탈퇴 시 파기 |
| 휴대폰 번호 | `IdentityVerification.phone` | 개인정보 | 암호화 + 블라인드 인덱스 (번호로 회원 찾기) | `010-****-5678` | 탈퇴 시 파기 |
| 빌링키 (토스 billingKey, 이지페이 batchKey) | `PaymentMethod.billingKey` | 결제 자격 증명 | 암호화 | 노출 안 함 | 카드 삭제·탈퇴 시 PG에서도 삭제 |
| PG 시크릿 키, 이지페이 MID | 설정 | 비밀 설정 | **저장소에 커밋하지 않음**. 환경변수로 주입 | - | - |
| 카드사, 카드 뒤 4자리 | `PaymentMethod` | 개인정보 (약함) | 평문 | 그대로 | 카드 삭제 시 파기 |
| 결제·PG 요청 기록 | `Payment`, `PgTransaction` | 거래기록 | 평문 | 본인에게만 | **5년** 보관, 탈퇴 후 분리 보관 |
| 대여 기록 (요금 내역) | `Rental` | 거래기록 | 평문 | 본인에게만 | **5년** 보관 (계약 기록) |
| 약관 동의 이력 | `TermsAgreement` | 동의 기록 | 평문 | 본인에게만 | 보관 기간 결정 필요 |
| 재가입 제한 값 (CI 블라인드 인덱스) | `WithdrawnIdentity` | 가명정보에 가까움 (같은 키로 대조 가능) | HMAC 값만 | 노출 안 함 | 탈퇴 후 30일, 보존 기한 배치가 파기 (ADR-0010) |
| 패널티 기록 (종류, 메모, 금액, 시각) | `Penalty` | 제재 기록 | 평문. 메모(`note`)에 개인정보를 쓰지 않는다 (운영 규칙) | 본인에게만 | 보관 기간 결정 필요 (청구되면 거래기록 5년) |
| 운행 금지 구역 위반 (구역, 진입·이탈 시각) | `ZoneViolation` | 개인위치정보 (대여와 연결) | 평문 | 본인에게만 (대여 단위) | 위치 보고와 같은 기준으로 정해야 함 (결정 필요) |
| 이용권·사용량 | `MemberPass`, `PassUsage` | 거래기록 (구매가 생기면) | 평문 | 본인에게만 | 지금은 관리자 지급만. 구매가 생기면 5년 |
| 대여 중 이동 경로 | `LocationReport` + `Rental` | 개인위치정보 (회원과 연결될 때) | 평문 (암호화 여부 결정 필요) | 본인 영수증에만 | 이용·제공사실 확인자료 **6개월 이상** 보존. 위치 보고 원본은 받은 뒤 180일에 파기 (보존 기한 배치) |

근거 (2026-12-04 조사, 2차 자료 포함. 출시 전에 현행 조문과 법무 확인 필요):

- 암호화 의무 대상: 주민등록번호, 여권번호, 운전면허번호, 외국인등록번호, 신용카드번호, 계좌번호, 생체인식정보, 그리고 비밀번호 같은 인증정보 (「개인정보의 안전성 확보조치 기준」 제7조). 이름·휴대폰 번호·생년월일은 의무 대상이 아니지만, 유출 시 피해를 줄이려고 내부 정책으로 암호화한다.
- 주민등록번호는 법령 근거가 있을 때만 처리할 수 있다 (개인정보보호법 제24조의2). 운전면허번호 같은 고유식별정보는 별도 동의(`UNIQUE_ID_PROCESSING`)를 받는다 (제24조).
- 대금결제·재화 공급 기록, 계약·청약철회 기록은 5년 (전자상거래법 시행령 제6조).
- 위치정보 수집·이용·제공사실 확인자료는 6개월 이상 보존 (위치정보법 제16조로 알고 있으나 조문은 미확인).
- 전동킥보드 이용 자격(원동기장치자전거 면허 이상, 연령 기준)은 도로교통법 기준을 출시 전에 다시 확인한다.

## 5. 흐름

### 5.1 가입, 면허 등록, 카드 등록

```mermaid
sequenceDiagram
    participant App as 이용자 앱
    participant IdP as 본인확인기관
    participant S as 서버
    participant Lic as 면허 진위확인
    participant PG as PG

    App->>IdP: 본인인증 (휴대폰)
    IdP-->>App: 인증 결과 토큰
    App->>S: POST /api/v1/members (토큰, 약관 동의)
    S->>IdP: IdentityVerifier.verify(토큰)
    IdP-->>S: CI, 이름, 생년월일, 휴대폰
    S->>S: 나이 조건 확인, CI 블라인드 인덱스로 중복 가입 확인
    S->>S: Member, IdentityVerification(암호화), TermsAgreement 저장

    App->>S: POST /api/v1/members/me/license (면허번호, 고유식별정보 처리 동의)
    S->>Lic: LicenseVerifier.verify(이름, 생년월일, 면허번호)
    Lic-->>S: 유효 / 정지·취소 / 불일치
    S->>S: DriverLicense 저장 (면허번호 암호화)

    App->>S: POST /api/v1/members/me/payment-methods/registrations
    S->>S: 기본 PG 선택, 토스면 customerKey(UUID) 발급
    S->>PG: (이지페이만) 등록창 요청 /api/ep9/trades/webpay
    S-->>App: PG, 등록창 정보 (토스: customerKey / 이지페이: authPageUrl)
    App->>PG: 카드 등록창에서 카드 입력
    PG-->>App: 인증 결과 (토스: authKey / 이지페이: authorizationId)
    App->>S: POST /api/v1/members/me/payment-methods (PG, 인증 결과)
    S->>PG: issueBillingKey (트랜잭션 밖)
    PG-->>S: 빌링키, 카드사, 뒤 4자리
    S->>S: PaymentMethod 저장 (pgProvider, 빌링키 암호화)
```

### 5.2 대여

`RentService.rent(memberId, deviceId)`, 한 트랜잭션:

1. 회원, 본인인증, 면허, 결제수단, 미납 여부를 읽는다 (application은 읽기만).
2. `RentalEligibilityPolicy.check(...)`: 회원이 ACTIVE인가, 나이 조건, 면허가 지금 유효한가, 결제수단이 있는가, 미납이 없는가. **판단은 도메인 정책이 한다.**
3. `device.startRental()`: 대여 가능 상태가 아니면 예외. `AVAILABLE → IN_USE`.
4. 지금 적용되는 요금 정책을 찾아 `Rental`(ACTIVE, `farePolicyId` 고정)을 저장한다.
5. `RentalResult`로 바꿔 반환한다.

> 같은 기기에 두 요청이 동시에 오면 1~3 사이에서 둘 다 `AVAILABLE`을 읽을 수 있다. MVP는 이걸 막지 않고 Phase 3에서 동시 요청을 넣어 **실제로 깨지는지 먼저 확인**한다.

### 5.3 반납과 결제

```mermaid
sequenceDiagram
    participant C as RentalController
    participant R as ReturnService
    participant H as RentalPaymentHandler
    participant P as PaymentService
    participant PG as PaymentGateway

    C->>R: returnDevice(memberId, rentalId, 위치)
    Note over R: 트랜잭션 1: rental.end, device.endRental, FareCalculator
    R-->>C: RentalResult (요금 확정, 결제 대기)
    R--)H: RentalEnded (커밋 후)
    H->>P: payForRental(rentalId)
    Note over P: 트랜잭션 2: Payment READY(orderId) 저장, PgTransaction(멱등 키) 저장 → IN_PROGRESS
    P->>PG: resolve(카드의 PG).approve(멱등 키, 금액, 빌링키)  [트랜잭션 밖]
    PG-->>P: 승인 / 거절 / 응답 없음
    Note over P: 트랜잭션 3: 결과 기록. 승인 금액 불일치면 망취소. 기록 실패면 IN_PROGRESS로 남아 대사가 확정
    Note over P: APPROVED → rental.markPaid / FAILED → rental.markPaymentFailed / UNKNOWN → 대사 대상
```

- **PG 호출은 DB 트랜잭션 밖에서 한다.** 트랜잭션 안에서 외부 호출을 하면 PG가 느릴 때 DB 커넥션을 붙잡고, 롤백돼도 PG 승인은 되돌아가지 않는다.
- 반납(`ReturnService`)과 결제(`PaymentService`)는 서로 호출하지 않고 `RentalEnded` 이벤트로 이어진다. 반납 서비스가 결제까지 알면 뚱뚱해진다.
- 커밋 후 결제 처리 전에 서버가 죽으면 결제가 빠진다. 반납 1분 후에도 결제가 시작되지 않은 대여를 찾는 누락 스캔으로 메우고, 이벤트와 스캔이 겹쳐도 `Payment`의 `@Version`으로 한 번만 승인한다 ([ADR-0005](adr/0005-payment-reliability.md)).

### 5.4 레이어별 클래스 (대여·반납·결제)

```mermaid
classDiagram
    direction TB

    namespace presentation {
        class RentalController {
            +rent(memberId, RentRequest) RentalResponse
            +returnDevice(memberId, id, ReturnRequest) RentalResponse
        }
    }

    namespace application {
        class RentService {
            <<Transactional>>
            +rent(memberId, deviceId) RentalResult
        }
        class ReturnService {
            <<Transactional>>
            +returnDevice(memberId, rentalId, latitude, longitude) RentalResult
        }
        class RentalPaymentHandler {
            +on(RentalEnded)
        }
        class PaymentService {
            +payForRental(rentalId)
            +retry(memberId, paymentId)
            +cancel(paymentId, amount, reason)
        }
    }

    namespace domain {
        class RentalEligibilityPolicy {
            <<object>>
        }
        class FareCalculator {
            <<object>>
        }
        class RentalRepository {
            <<interface>>
        }
        class DeviceRepository {
            <<interface>>
        }
        class PaymentRepository {
            <<interface>>
        }
        class PaymentGatewayResolver {
            <<port>>
        }
    }

    namespace infrastructure {
        class RentalRepositoryAdapter
        class DeviceRepositoryAdapter
        class PaymentRepositoryAdapter
        class PaymentGatewayRouter
        class TossPaymentsGateway
        class EasyPayGateway
    }

    RentalController --> RentService
    RentalController --> ReturnService
    RentService --> RentalEligibilityPolicy
    RentService --> RentalRepository
    RentService --> DeviceRepository
    ReturnService --> FareCalculator
    ReturnService --> RentalRepository
    ReturnService --> DeviceRepository
    RentalPaymentHandler --> PaymentService
    PaymentService --> PaymentRepository
    PaymentService --> PaymentGatewayResolver
    RentalRepositoryAdapter ..|> RentalRepository
    DeviceRepositoryAdapter ..|> DeviceRepository
    PaymentRepositoryAdapter ..|> PaymentRepository
    PaymentGatewayRouter ..|> PaymentGatewayResolver
    PaymentGatewayRouter --> TossPaymentsGateway
    PaymentGatewayRouter --> EasyPayGateway
```

대여와 반납을 `RentalService` 하나에 두지 않고 `RentService`, `ReturnService`로 나눴다. 반납은 요금 계산과 이벤트 발행까지 맡아서, 한 클래스에 두면 그 클래스만 커진다.

## 6. 패키지 구성 (MVP 전체)

```
com.whik
├── WhikApiApplication.kt
├── presentation
│   ├── member      MemberController, LicenseController, PaymentMethodController (+ Request/Response)
│   ├── device      DeviceController (+ Request/Response)
│   ├── rental      RentalController (+ Request/Response)
│   └── payment     PaymentController (+ Request/Response)
├── application
│   ├── member      JoinService, LicenseService, PaymentMethodService (+ Command/Result)
│   ├── device      DeviceService, LocationReportService (+ Command/Result)
│   ├── rental      RentService, ReturnService (+ Result)
│   └── payment     PaymentService, PaymentCancelService, PaymentReconcileService, NetCancelSender, RentalPaymentHandler, PaymentScheduler (+ Result)
├── domain
│   ├── member      Member, MemberStatus, TermsAgreement, TermsType, 저장소
│   ├── identity    IdentityVerification, DriverLicense, 값 객체(CI·이름·생년월일·휴대폰·면허번호), IdentityVerifier, LicenseVerifier, 저장소
│   ├── device      Device, DeviceStatus, GeoPoint, 저장소
│   ├── rental      Rental, RentalStatus, RentalEligibilityPolicy, RentalEnded, 저장소
│   ├── pricing     FarePolicy, Fare, FareCalculator, 저장소
│   ├── payment     PaymentMethod, Payment, PgTransaction, PaymentStatus, PgProvider, PaymentGateway, PaymentGatewayResolver, 저장소
│   └── telemetry   LocationReport, 저장소
├── infrastructure
│   ├── <도메인>    XxxJpaRepository, XxxRepositoryAdapter
│   ├── identity    FakeIdentityVerifier, FakeLicenseVerifier
│   └── payment     TossPaymentsGateway, EasyPayGateway (+ 메시지 인증 검증), PaymentGatewayRouter, PG 요청·응답 DTO
└── support
    ├── config      JpaConfig, ClockConfig
    ├── error       ErrorCode, WhikException
    ├── web         ErrorResponse, GlobalExceptionHandler, 회원 ID 헤더 처리
    ├── crypto      개인정보 암복호화(AES-GCM), 블라인드 인덱스(HMAC), 암호화 컨버터 공통부 (ADR-0004)
    └── tx          TransactionRunner (외부 호출을 트랜잭션 밖에 두려고 구간별 트랜잭션)
```

## 7. 결정 대기와 결정된 것

코드 가이드와 진행 원칙에 따라, 아래는 **구현하면서 그 문제를 만났을 때** 후보를 직접 만들어 비교하고 고른다.

| 항목 | 후보 | 비교할 것 |
|---|---|---|
| 개인정보 암복호화 방식 | **잠정 결정: JPA `AttributeConverter`** ([ADR-0004](adr/0004-personal-data-encryption.md)). 명시적 포트와의 비교 EXP TBD | 엔티티가 평문을 들고 있는가, 키가 DB로 넘어가는가, 테스트 용이성, 레이어 규칙과 맞는가 |
| 암호화 키 관리 | 환경변수 키 / 클라우드 KMS 봉투 암호화 | 키 교체(키 버전), 로컬 개발 편의 |
| 블라인드 인덱스 | **결정: HMAC-SHA256 (별도 키)** ([ADR-0004](adr/0004-personal-data-encryption.md)) | 검색 가능 범위, 유출 시 추측 가능성 |
| 반납 → 결제 연결의 신뢰성 | **잠정 결정: 커밋 후 이벤트 + 누락 스캔** ([ADR-0005](adr/0005-payment-reliability.md)). 아웃박스는 재검토 후보 | 서버가 죽었을 때 결제 누락, 중복 실행 |
| `UNKNOWN` 결제 대사 | **잠정 결정: 주기 대사 배치** ([ADR-0005](adr/0005-payment-reliability.md)) | 이중 결제 0건 보장, 지연 |
| 쿼리 방식 | QueryDSL / MyBatis / Kotlin JDSL / Spring Data 기본 | [study-log](study-log.md) Phase 1 기록 참고 |
| PG 서킷 브레이커 설정값 | 창 크기, 실패율·느린 호출 기준, 열림 유지 시간 | 실측(EXP)으로 조정. 지금은 기본값 ([ADR-0003](adr/0003-pg-integration.md)) |
| 스키마 관리 | **결정: Flyway + `ddl-auto: validate`** (도구 선택이라 ADR 없음) | |

