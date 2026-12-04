# 기능 MVP 설계 (Phase 2)

- 상태: 초안 (리뷰 대기)
- 날짜: 2026-12-04
- 관련: [ADR-0002 코드 구조](adr/0002-module-structure.md), [문제 정의서](01-problem-definition.md), [서비스 기획서](service/service-overview.md)

## 1. 범위

**대여 한 사이클이 DB(PostgreSQL + Spring Data JPA)만으로 정확하게 돈다.** 성능은 아직 신경 쓰지 않는다. 데이터를 넣고 테스트하다가 문제가 보이면 그때 개선한다.

| 포함 | 제외 (MVP 이후) |
|---|---|
| 기기 등록, 주변 기기 조회 | 결제 (Mock PG) |
| 대여, 반납 | 기기 잠금 해제·잠금 명령 |
| 기기 위치·상태 보고 수신 | 지오펜스 (감속, 주차 금지) |
| 요금 계산 (잠금 해제 + 분당 + 심야 할증) | 운영 작업, 할인 상품 |
| | 회원가입·인증 (요청 헤더로 회원 ID를 받는다) |

### API

| 메서드 | 경로 | 하는 일 | 호출자 |
|---|---|---|---|
| POST | `/devices` | 기기 등록 | 관리자 |
| GET | `/devices/nearby?lat=&lng=&radius=` | 반경 안 대여 가능 기기 | 이용자 앱 |
| POST | `/devices/{id}/reports` | 위치·배터리 보고 | 기기(시뮬레이터) |
| POST | `/rentals` | 대여 시작 | 이용자 앱 |
| POST | `/rentals/{id}/return` | 반납 + 요금 확정 | 이용자 앱 |
| GET | `/rentals/{id}` | 대여 내역 (요금 항목 포함) | 이용자 앱 |

## 2. 레이어와 패키지

모듈 하나(`apps/api`) 안에서 레이어를 최상위 패키지로 나누고, 그 아래를 도메인으로 나눈다. 여러 레이어가 함께 쓰는 것과 설정은 `support`에 둔다. 배치 규칙의 전체와 모호할 때의 판단 기준은 [코드 가이드](CODE_GUIDE.md)를 따른다.

```mermaid
flowchart LR
    P[presentation] --> A[application]
    A --> D[domain]
    I[infrastructure] --> D
    P & A & D & I --> S[support]
```

| 레이어 | 패키지 | 담는 것 | 의존해도 되는 레이어 |
|---|---|---|---|
| presentation | `com.whik.presentation.<도메인>` | Controller, 요청·응답 DTO | application, support |
| application | `com.whik.application.<도메인>` | 유스케이스 서비스. **트랜잭션 경계** (`@Transactional`) | domain, support |
| domain | `com.whik.domain.<도메인>` | 엔티티, 값 객체, 상태 enum, 도메인 서비스, **저장소 인터페이스** | support (JPA 어노테이션 허용) |
| infrastructure | `com.whik.infrastructure.<도메인>` | 저장소 구현 (Spring Data JPA), 이후 외부 연동 | domain, support |
| support | `com.whik.support.<용도>` | 설정(`@Configuration`), 공통 예외·에러 응답, 전역 예외 처리 | 없음 |

- 컨트롤러는 엔티티를 그대로 응답하지 않고 응답 DTO로 바꾼다. 엔티티 구조를 바꿀 때 API가 같이 깨지지 않게 하려는 것이다.
- 규칙은 컴파일러가 막지 않는다 (모듈이 하나다). [코드 가이드](CODE_GUIDE.md)의 규칙은 예외 없이 지키고, 위반이 반복되면 ArchUnit을 도입한다.

### 저장소: 도메인 인터페이스 + 인프라 어댑터

```kotlin
// domain: 도메인이 필요로 하는 연산만 선언
interface DeviceRepository {
    fun save(device: Device): Device
    fun findById(id: Long): Device?
    fun findRentableNear(center: GeoPoint, radiusMeters: Int): List<Device>
}

// infrastructure: Spring Data JPA로 구현
interface DeviceJpaRepository : JpaRepository<Device, Long>
class DeviceRepositoryAdapter(private val jpa: DeviceJpaRepository) : DeviceRepository
```

**이 방식을 고른 이유**: 나중에 주변 조회를 PostGIS나 다른 저장소로 바꿔 비교할 때, `infrastructure`의 구현만 갈아 끼우면 된다. 바로 이 프로젝트의 진행 방식("문제를 만나면 후보를 바꿔 끼우며 비교")이다.

**대가**: 저장소마다 어댑터 클래스가 하나씩 생긴다. 도메인 인터페이스가 Spring Data `JpaRepository`를 직접 상속하면 이 클래스가 없어지지만, 그러면 `infrastructure` 레이어가 비고 구현을 바꿔 끼울 지점도 사라진다.

## 3. 도메인 모델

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
            +endRental(position: GeoPoint)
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
            +distanceMetersTo(other: GeoPoint) Double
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
        }
        class RentalStatus {
            <<enumeration>>
            ACTIVE
            ENDED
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

    namespace member {
        class Member {
            <<Entity>>
            -Long id
            -String name
        }
    }

    Device --> DeviceStatus
    Device *-- GeoPoint
    Rental --> RentalStatus
    Rental *-- Fare
    Rental ..> Device : deviceId
    Rental ..> Member : memberId
    Rental ..> FarePolicy : farePolicyId
    FareCalculator ..> FarePolicy : 읽음
    FareCalculator ..> Fare : 만듦
    LocationReport ..> Device : deviceId
```

### 나눈 기준

| 도메인 | 책임 | 왜 따로 두는가 |
|---|---|---|
| device | 기기의 **물리적 현재 상태** (위치, 배터리, 상태) | 위치 보고로 초마다 바뀐다. 대여와 바뀌는 속도·이유가 다르다 |
| rental | 이용자와의 **거래** (언제 빌려 언제 반납, 얼마) | 한 건도 틀리면 안 되는 데이터. 기기 상태와 어긋나는 순간이 버그의 원천이라 ([문제 정의서 1.3](01-problem-definition.md#13-상태-모델)) 둘을 명시적으로 분리한다 |
| pricing | 요금 정책과 계산 | 정책이 바뀌어도 **대여 시작 시점의 정책**으로 계산해야 한다. Rental은 `farePolicyId`로 그 시점 정책을 고정한다 |
| telemetry | 위치 보고 **이력** | 계속 쌓이기만 하고 조회는 드물다. 현재 위치(device)와 성격이 정반대라서 테이블을 처음부터 나눈다 |
| member | 이용자 | MVP에서는 ID와 이름만 |

### 설계 원칙

- **도메인 사이는 객체가 아니라 ID로 참조한다.** `Rental`은 `Device`를 필드로 들지 않고 `deviceId`만 든다.
  - 대여와 기기를 각자 다른 단위로 저장·잠금할 수 있다 (동시 대여 문제를 만났을 때 선택지가 넓다).
  - `rental.device.member...`처럼 지연 로딩이 줄줄이 이어지지 않는다.
  - 대가: 대여 내역에 기기 정보를 같이 보여주려면 따로 조회해야 한다.
- **상태 변경은 엔티티 메서드로만 한다.** `device.status = IN_USE` 대신 `device.startRental()`. 메서드 안에서 "대여 가능한 상태인가"를 검사한다.
- **금액은 `Long`(원)이다.** `Double`은 0.1 + 0.2 같은 오차가 생긴다.
- **늦게 도착한 위치 보고는 현재 위치를 덮어쓰지 않는다.** `applyReport`가 `reportedAt`이 `lastReportedAt`보다 이전이면 무시한다. 이력(`LocationReport`)에는 그대로 남긴다.
- `RentalStatus`는 MVP에서 `ACTIVE`, `ENDED`만 쓴다. `REQUESTED`·`CANCELLED`(잠금 해제), `PAID`·`PAYMENT_FAILED`(결제)는 해당 기능을 붙일 때 추가한다.

## 4. 레이어를 가로지르는 흐름: 대여·반납

```mermaid
classDiagram
    direction TB

    namespace presentation {
        class RentalController {
            +rent(memberId, RentRequest) RentalResponse
            +returnDevice(memberId, id, ReturnRequest) RentalResponse
        }
        class RentRequest {
            -Long deviceId
        }
        class ReturnRequest {
            -Double latitude
            -Double longitude
        }
        class RentalResponse
    }

    namespace application {
        class RentalService {
            <<Transactional>>
            +rent(memberId, deviceId) RentalResult
            +returnDevice(memberId, rentalId, latitude, longitude) RentalResult
        }
        class RentalResult {
            <<data class>>
        }
    }

    namespace domain {
        class RentalRepository {
            <<interface>>
        }
        class DeviceRepository {
            <<interface>>
        }
        class FarePolicyRepository {
            <<interface>>
            +findEffectiveAt(at) FarePolicy
        }
        class FareCalculator {
            <<object>>
        }
    }

    namespace infrastructure {
        class RentalRepositoryAdapter
        class RentalJpaRepository {
            <<interface>>
        }
        class DeviceRepositoryAdapter
        class DeviceJpaRepository {
            <<interface>>
        }
    }

    RentalController --> RentalService
    RentalController ..> RentRequest
    RentalController ..> ReturnRequest
    RentalController ..> RentalResponse
    RentalService --> RentalRepository
    RentalService --> DeviceRepository
    RentalService --> FarePolicyRepository
    RentalService --> FareCalculator
    RentalService ..> RentalResult : 만듦
    RentalController ..> RentalResult : Response로 변환
    RentalRepositoryAdapter ..|> RentalRepository
    RentalRepositoryAdapter --> RentalJpaRepository
    DeviceRepositoryAdapter ..|> DeviceRepository
    DeviceRepositoryAdapter --> DeviceJpaRepository
```

`RentalService.rent()` 한 트랜잭션 안에서 하는 일:

1. `deviceRepository.findById(deviceId)`로 기기를 읽는다.
2. `device.startRental()`: 대여 가능 상태가 아니면 예외. `AVAILABLE → IN_USE`.
3. `farePolicyRepository.findEffectiveAt(clock.instant())`로 지금 적용되는 요금 정책을 찾는다.
4. `Rental`(ACTIVE, `farePolicyId` 고정)을 저장한다.
5. 엔티티를 `RentalResult`로 바꿔 반환한다. 컨트롤러는 이걸 `RentalResponse`로 바꾼다 (엔티티는 트랜잭션 밖으로 나가지 않는다).

> 같은 기기에 두 요청이 동시에 오면 1~2 사이에서 둘 다 `AVAILABLE`을 읽을 수 있다. MVP는 이걸 막지 않고 Phase 3에서 동시 요청을 넣어 **실제로 깨지는지 먼저 확인**한다. 확인되면 그때 락·조건부 UPDATE 등을 비교한다.

## 5. 패키지 구성 (MVP 전체)

```
com.whik
├── WhikApiApplication.kt
├── presentation
│   ├── device      DeviceController, RegisterDeviceRequest, NearbyDeviceResponse, LocationReportRequest
│   └── rental      RentalController, RentRequest, ReturnRequest, RentalResponse
├── application
│   ├── device      DeviceService (등록, 주변 조회), LocationReportService (보고 수신), RegisterDeviceCommand, DeviceResult, NearbyDeviceResult
│   └── rental      RentalService (대여, 반납), RentalResult
├── domain
│   ├── device      Device, DeviceStatus, GeoPoint, DeviceRepository
│   ├── rental      Rental, RentalStatus, RentalRepository
│   ├── pricing     FarePolicy, Fare, FareCalculator, FarePolicyRepository
│   ├── telemetry   LocationReport, LocationReportRepository
│   └── member      Member, MemberRepository
└── infrastructure
    ├── device      DeviceJpaRepository, DeviceRepositoryAdapter
    ├── rental      RentalJpaRepository, RentalRepositoryAdapter
    ├── pricing     FarePolicyJpaRepository, FarePolicyRepositoryAdapter
    ├── telemetry   LocationReportJpaRepository, LocationReportRepositoryAdapter
    └── member      MemberJpaRepository, MemberRepositoryAdapter
└── support
    ├── config      JpaConfig, ClockConfig (시간을 주입받아 테스트에서 고정)
    ├── error       ErrorCode, WhikException (도메인·응용 계층이 던지는 공통 예외)
    └── web         ErrorResponse, GlobalExceptionHandler (@RestControllerAdvice), 회원 ID 헤더 처리
```

## 6. 구현하며 정할 것 (Phase 2)

- 주변 조회 쿼리: 위도·경도 범위(사각형)로 먼저 거르고 하버사인 거리로 반경 밖을 뺀다. 인덱스는 `(latitude, longitude)` B-tree로 시작.
- 스키마 관리: JPA `ddl-auto` / Flyway
- 예외 체계와 에러 응답 형식
- 테스트 범위: 도메인 단위 테스트, 저장소·API 통합 테스트(Testcontainers)
