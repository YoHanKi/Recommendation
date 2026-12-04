# 기능 MVP 설계 (Phase 2)

- 상태: 초안 (리뷰 대기)
- 날짜: 2026-12-04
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

외부 기관(본인확인기관, 운전면허 진위확인, PG)은 domain에 포트 인터페이스를 두고, infrastructure에 가짜 구현을 먼저 둔다. PG를 실제 테스트 환경과 연동할지는 결정이 필요하다 (7장).

### API

| 메서드 | 경로 | 하는 일 | 호출자 |
|---|---|---|---|
| POST | `/members` | 가입 (본인인증 결과 토큰 + 약관 동의) | 이용자 앱 |
| POST | `/members/me/license` | 운전면허 등록·진위 확인 | 이용자 앱 |
| POST | `/members/me/payment-methods` | 카드 등록 (PG가 준 `authKey`로 빌링키 발급) | 이용자 앱 |
| DELETE | `/members/me/payment-methods/{id}` | 카드 삭제 | 이용자 앱 |
| POST | `/devices` | 기기 등록 | 관리자 |
| GET | `/devices/nearby?lat=&lng=&radius=` | 반경 안 대여 가능 기기 | 이용자 앱 |
| POST | `/devices/{id}/reports` | 위치·배터리 보고 | 기기(시뮬레이터) |
| POST | `/rentals` | 대여 시작 (자격 확인 포함) | 이용자 앱 |
| POST | `/rentals/{id}/return` | 반납 + 요금 확정 (결제는 이어서 비동기) | 이용자 앱 |
| GET | `/rentals/{id}` | 대여 내역 (요금 항목, 결제 상태) | 이용자 앱 |
| POST | `/payments/{id}/retry` | 미납 재결제 | 이용자 앱 |
| POST | `/payments/{id}/cancel` | 결제 취소(전액·부분) | 관리자 |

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
class FakePaymentGateway : PaymentGateway
```

**이 방식을 고른 이유**: 주변 조회를 다른 저장소로 바꿔 비교하거나 가짜 PG를 실제 PG로 바꿀 때 `infrastructure`의 구현만 갈아 끼우면 된다.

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
            -String customerKey
            -BillingKey billingKey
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
            -Long amount
            -Long balanceAmount
            -PaymentStatus status
            -String pgPaymentKey
            -String failureCode
            -Instant requestedAt
            -Instant approvedAt
            +markInProgress()
            +approve(pgPaymentKey, at)
            +fail(code, message)
            +markUnknown()
            +cancel(amount, reason, at) PaymentCancel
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
        class PaymentCancel {
            <<Entity>>
            -Long id
            -Long paymentId
            -Long amount
            -String reason
            -String pgTransactionKey
            -Instant canceledAt
        }
        class PaymentGateway {
            <<port>>
            +issueBillingKey(customerKey, authKey) BillingKeyResult
            +approve(request) ApprovalResult
            +cancel(pgPaymentKey, amount, reason) CancelResult
            +findByOrderId(orderId) ApprovalResult
            +deleteBillingKey(billingKey)
        }
    }

    Payment --> PaymentStatus
    Payment "1" *-- "0..*" PaymentCancel
    Payment ..> PaymentMethod : paymentMethodId
```

```mermaid
stateDiagram-v2
    [*] --> READY: 결제 생성 (orderId 발급)
    READY --> IN_PROGRESS: PG 승인 요청 직전
    IN_PROGRESS --> APPROVED: 승인
    IN_PROGRESS --> FAILED: 거절 (한도, 정지 카드 등)
    IN_PROGRESS --> UNKNOWN: 응답 없음 (타임아웃)
    UNKNOWN --> APPROVED: orderId로 조회해 대사
    UNKNOWN --> FAILED: orderId로 조회해 대사
    APPROVED --> PARTIAL_CANCELED: 부분 취소
    APPROVED --> CANCELED: 전액 취소
    PARTIAL_CANCELED --> CANCELED: 남은 금액 취소
```

- **카드번호·CVC·유효기간은 서버가 받지 않는다.** 이용자는 PG 결제창에 카드를 입력하고, 서버는 PG가 돌려준 일회성 `authKey`로 빌링키를 발급받아 저장한다. 서버가 보관하는 카드 정보는 카드사와 뒤 4자리뿐이다.
- **빌링키는 암호화 대상이다.** `customerKey`와 함께 있으면 결제가 가능한 자격 증명이다. `customerKey`는 추측할 수 없는 UUID로 만든다 (자동 증가 숫자 금지).
- **`orderId`가 멱등 키다.** 결제 한 건에 `orderId` 하나를 미리 만들어 저장한 뒤 PG를 호출한다. 재시도는 같은 `orderId`로 하고, 응답이 없으면(`UNKNOWN`) 다시 승인하지 않고 `orderId`로 조회해 상태를 맞춘다. 이중 결제를 막는 핵심이다.
- `rentalId`에 unique 제약을 건다. 대여 한 건에 결제 한 건이다. 재결제는 새 `Payment`가 아니라 같은 결제의 재시도다.
- 결제·취소 기록은 탈퇴 후에도 5년 보관한다 (4장).

## 4. 데이터 분류와 보관

**이 표가 개인정보 필드의 기준이다.** 새 개인정보 필드는 코드보다 이 표에 먼저 추가한다 (코드 가이드 1.4).

| 데이터 | 위치 | 분류 | 저장 방식 | 응답·화면 | 보관·파기 |
|---|---|---|---|---|---|
| 주민등록번호 | - | 고유식별정보 | **수집하지 않음** | - | - |
| 카드번호, CVC, 유효기간 | - | 결제정보 | **받지 않음** (PG 결제창이 받음) | - | - |
| 운전면허번호 | `DriverLicense.licenseNumber` | 고유식별정보 | 암호화 (법정 의무) | 뒤 일부만 | 탈퇴 시 파기 |
| CI | `IdentityVerification.ci` | 개인식별정보 | 암호화 + 블라인드 인덱스 (중복 가입 확인) | 노출 안 함 | 탈퇴 시 파기 (부정 재가입 방지용 보관은 결정 필요) |
| 이름 | `IdentityVerification.name` | 개인정보 | 암호화 (내부 정책) | `홍*동` | 탈퇴 시 파기 |
| 생년월일 | `IdentityVerification.birthDate` | 개인정보 | 암호화 (내부 정책) | 노출 안 함 (나이 판단에만 사용) | 탈퇴 시 파기 |
| 휴대폰 번호 | `IdentityVerification.phone` | 개인정보 | 암호화 + 블라인드 인덱스 (번호로 회원 찾기) | `010-****-5678` | 탈퇴 시 파기 |
| 빌링키 | `PaymentMethod.billingKey` | 결제 자격 증명 | 암호화 | 노출 안 함 | 카드 삭제·탈퇴 시 PG에서도 삭제 |
| 카드사, 카드 뒤 4자리 | `PaymentMethod` | 개인정보 (약함) | 평문 | 그대로 | 카드 삭제 시 파기 |
| 결제·취소 기록 | `Payment`, `PaymentCancel` | 거래기록 | 평문 | 본인에게만 | **5년** 보관, 탈퇴 후 분리 보관 |
| 대여 기록 (요금 내역) | `Rental` | 거래기록 | 평문 | 본인에게만 | **5년** 보관 (계약 기록) |
| 약관 동의 이력 | `TermsAgreement` | 동의 기록 | 평문 | 본인에게만 | 보관 기간 결정 필요 |
| 대여 중 이동 경로 | `LocationReport` + `Rental` | 개인위치정보 (회원과 연결될 때) | 평문 (암호화 여부 결정 필요) | 본인 영수증에만 | 이용·제공사실 확인자료 **6개월 이상** 보존, 목적 달성 후 파기 |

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
    App->>S: POST /members (토큰, 약관 동의)
    S->>IdP: IdentityVerifier.verify(토큰)
    IdP-->>S: CI, 이름, 생년월일, 휴대폰
    S->>S: 나이 조건 확인, CI 블라인드 인덱스로 중복 가입 확인
    S->>S: Member, IdentityVerification(암호화), TermsAgreement 저장

    App->>S: POST /members/me/license (면허번호, 고유식별정보 처리 동의)
    S->>Lic: LicenseVerifier.verify(이름, 생년월일, 면허번호)
    Lic-->>S: 유효 / 정지·취소 / 불일치
    S->>S: DriverLicense 저장 (면허번호 암호화)

    App->>PG: 카드 등록창 (customerKey)
    PG-->>App: authKey (일회성)
    App->>S: POST /members/me/payment-methods (authKey)
    S->>PG: issueBillingKey(customerKey, authKey)
    PG-->>S: billingKey, 카드사, 뒤 4자리
    S->>S: PaymentMethod 저장 (빌링키 암호화)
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
    Note over P: 트랜잭션 2: Payment READY(orderId) 저장 → IN_PROGRESS
    P->>PG: approve(orderId, 금액, 빌링키)  [트랜잭션 밖]
    PG-->>P: 승인 / 거절 / 응답 없음
    Note over P: 트랜잭션 3: APPROVED·FAILED·UNKNOWN 기록, rental.markPaid / markPaymentFailed
```

- **PG 호출은 DB 트랜잭션 밖에서 한다.** 트랜잭션 안에서 외부 호출을 하면 PG가 느릴 때 DB 커넥션을 붙잡고, 롤백돼도 PG 승인은 되돌아가지 않는다.
- 반납(`ReturnService`)과 결제(`PaymentService`)는 서로 호출하지 않고 `RentalEnded` 이벤트로 이어진다. 반납 서비스가 결제까지 알면 뚱뚱해진다.
- 커밋 후 결제 처리 전에 서버가 죽으면 결제가 빠진다. 이걸 어떻게 보장할지는 7장의 결정 대기 항목이다.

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
        class PaymentGateway {
            <<port>>
        }
    }

    namespace infrastructure {
        class RentalRepositoryAdapter
        class DeviceRepositoryAdapter
        class PaymentRepositoryAdapter
        class FakePaymentGateway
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
    PaymentService --> PaymentGateway
    RentalRepositoryAdapter ..|> RentalRepository
    DeviceRepositoryAdapter ..|> DeviceRepository
    PaymentRepositoryAdapter ..|> PaymentRepository
    FakePaymentGateway ..|> PaymentGateway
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
│   └── payment     PaymentService, RentalPaymentHandler, PaymentReconciler (+ Result)
├── domain
│   ├── member      Member, MemberStatus, TermsAgreement, TermsType, 저장소
│   ├── identity    IdentityVerification, DriverLicense, 값 객체(CI·이름·생년월일·휴대폰·면허번호), IdentityVerifier, LicenseVerifier, 저장소
│   ├── device      Device, DeviceStatus, GeoPoint, 저장소
│   ├── rental      Rental, RentalStatus, RentalEligibilityPolicy, RentalEnded, 저장소
│   ├── pricing     FarePolicy, Fare, FareCalculator, 저장소
│   ├── payment     PaymentMethod, Payment, PaymentCancel, PaymentStatus, PaymentGateway, 저장소
│   └── telemetry   LocationReport, 저장소
├── infrastructure
│   ├── <도메인>    XxxJpaRepository, XxxRepositoryAdapter
│   ├── identity    FakeIdentityVerifier, FakeLicenseVerifier
│   └── payment     FakePaymentGateway (실제 PG 연동 시 여기에 추가)
└── support
    ├── config      JpaConfig, ClockConfig
    ├── error       ErrorCode, WhikException
    ├── web         ErrorResponse, GlobalExceptionHandler, 회원 ID 헤더 처리
    └── crypto      개인정보 암복호화, 블라인드 인덱스 (방식은 7장에서 결정)
```

## 7. 결정 대기

코드 가이드와 진행 원칙에 따라, 아래는 **구현하면서 그 문제를 만났을 때** 후보를 직접 만들어 비교하고 고른다.

| 항목 | 후보 | 비교할 것 |
|---|---|---|
| 개인정보 암복호화 방식 | JPA `AttributeConverter` / 서비스에서 명시적 암복호화(포트) / DB `pgcrypto` / Jasypt | 엔티티가 평문을 들고 있는가, 키가 DB로 넘어가는가, 테스트 용이성, 레이어 규칙과 맞는가 |
| 암호화 키 관리 | 환경변수 키 / 클라우드 KMS 봉투 암호화 | 키 교체(키 버전), 로컬 개발 편의 |
| 블라인드 인덱스 | HMAC-SHA256 (별도 키) / 결정적 암호화 | 검색 가능 범위, 유출 시 추측 가능성 |
| 반납 → 결제 연결의 신뢰성 | 커밋 후 이벤트(`@TransactionalEventListener`) / 아웃박스 테이블 + 폴러 / 미결제 대여 주기 스캔 | 서버가 죽었을 때 결제 누락, 중복 실행 |
| `UNKNOWN` 결제 대사 | 즉시 재조회 / 주기 대사 배치 | 이중 결제 0건 보장, 지연 |
| 쿼리 방식 | QueryDSL / MyBatis / Kotlin JDSL / Spring Data 기본 | [study-log](study-log.md) Phase 1 기록 참고 |
| 스키마 관리 | JPA `ddl-auto` / Flyway | |

지금 정해야 하는 것:

- **PG 연동 수준**: 가짜 PG만 / 실제 PG 테스트 환경(예: 토스페이먼츠 테스트 키)까지. 본인확인기관과 면허 진위확인은 계약이 필요해서 가짜 구현만 한다.
