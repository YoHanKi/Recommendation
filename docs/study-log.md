# 설계 리뷰 기록

각 Phase의 설계 리뷰 질문에 대한 답변, 피드백, 리뷰 통과 날짜를 남긴다.

| Phase | 확인 날짜 | 메모 |
|---|---|---|
| 0 | | |
| 1 | | |
| 2 | | |
| 3 | | |

---

## Phase 0

### 내 답

1.
2.
3.
4.
5.
6.

### 피드백

### 새로 알게 된 것 / 아직 헷갈리는 것

---

## Phase 1

### 진행 로그

- 2026-12-04 기술 스택 결정 → [ADR-0001](adr/0001-tech-stack.md) (딥다이브 TBD)
- 2026-12-04 모듈 구조 결정 → [ADR-0002](adr/0002-module-structure.md), [DIVE-01](deep-dive/DIVE-01-gradle-modules-and-kotlin-spring.md). 후보 3개 중 "레이어별 모듈, 도메인은 패키지"를 느슨한 규칙으로 채택. 실행 단위는 api + simulator
- 2026-12-04 **트러블슈팅** `./gradlew build`가 `:apps:api:bootJar`에서 실패
  - 증상: `Could not find org.springframework.boot:spring-boot-docker-compose:.` (버전이 빈 문자열)
  - 원인: `developmentOnly` 구성은 `implementation`을 상속하지 않아서, convention 플러그인이 `implementation`에 건 Spring Boot BOM이 적용되지 않음
  - 해결: `developmentOnly(platform(libs.spring.boot.dependencies))` 추가
- 2026-12-04 쿼리 방식(QueryDSL 등)은 지금 정하지 않는다. 동적 쿼리가 처음 필요해지는 시점에 비교 실험으로 정한다. 그때를 위해 합의한 것:
  - 후보: QueryDSL(OpenFeign 포크), MyBatis, Kotlin JDSL, Spring Data JPA 기본(기준선)
  - 비교용 API 후보: 관리자 기기 검색 (선택 필터 + bbox + 정렬·페이징)
  - 비교 항목: 내부 동작·생성 SQL, 성능, 유지보수성, 생태계, 디버깅성, 결과 동등성 + 실행 계획, 메모리 할당·기동 시간, 페이징·정렬 처리
  - Device 설계 방향: Long 시퀀스 PK + 시리얼 unique 컬럼. 좌표는 lat·lng 컬럼. (당시엔 PostGIS 식 인덱스를 전제했으나, 아래 방향 전환으로 PostGIS 없이 `(latitude, longitude)` B-tree로 시작한다)
  - 공고 빈도 조사 결과(전체 통계 없음, 표본): JPA 8/8, MyBatis 5/8, QueryDSL 4/8, Kotlin JDSL은 공고에서 이름을 찾지 못함
- 2026-12-04 Testcontainers(PostGIS 18-3.7, Redis 8.12) 컨텍스트 테스트 통과 (이후 방향 전환으로 PostgreSQL 18만 사용). Docker가 꺼져 있으면 실패가 아니라 skip되므로 리포트에서 skipped 수를 확인할 것
- 2026-12-04 뼈대 리뷰 묶음 1(빌드 설정): `testImplementation(platform(BOM))` 중복 제거, `-Xjsr305=strict` 주석을 실제 적용 범위로 정정. 중복 제거 후 테스트 태스크가 UP-TO-DATE로 나와 클래스패스가 같음을 확인
- 2026-12-04 **방향 전환**: "정말 작은 프로젝트라고 생각하고, DB로 기능 구현 먼저 → 데이터를 넣고 테스트하며 문제를 만나면 기술 도입 → 테스트 후 선택"
  - ADR-0001 개정: PostGIS·Redis·Kafka를 채택에서 빼고 "문제가 확인되면 비교할 후보"로. compose·테스트에서 PostGIS·Redis·Kafka 제거, `postgres:18`만 사용
  - ADR-0002 개정: 레이어별 모듈 4개(A) → 앱 모듈 하나 + 레이어 패키지(D). `core`·`infrastructure` 모듈 삭제(소스 없었음). 패키지는 `com.whik.{presentation, application, domain, infrastructure}.<도메인>` + 공통·설정은 `support`
  - 코드 규칙을 [코드 가이드](CODE_GUIDE.md)로 명시: 규칙은 예외 없이, 모호한 경우는 가이드 2장 기준
  - 로드맵 재구성: Phase 2 기능 MVP(DB만) → Phase 3 데이터 투입 → Phase 4~ 실제로 만난 문제마다 개선. MVP 클래스 다이어그램은 [기능 MVP 설계](03-mvp-design.md) (리뷰 대기)
- 2026-12-04 커밋 이력에서 Claude 트레일러·작성자 제거(filter-branch) 후 main 강제 push, 기본 브랜치를 main으로 바꾸고 이전 작업 브랜치 삭제
- 2026-12-04 **레이어 규칙의 최우선 원칙**: "한쪽이 뚱뚱해지면 안 된다". 코드 가이드 1.0에 레이어별 "하는 일 / 뚱뚱해지는 신호 / 옮길 곳"과 크기 기준을 추가. 그에 따라 대여·반납 서비스를 `RentService`·`ReturnService`로 나누고, 대여 자격 판단은 도메인 정책 `RentalEligibilityPolicy`, 반납 → 결제는 이벤트로 연결
- 2026-12-04 도메인을 실무 수준으로 확장: 회원·약관 동의 이력, 본인인증(CI·이름·생년월일·휴대폰), 운전면허, 카드(PG 빌링키), 결제(멱등 `orderId`, `UNKNOWN` 대사, 부분 취소). 데이터 분류표로 암호화 대상·보관 기간을 정리 ([기능 MVP 설계 4장](03-mvp-design.md#4-데이터-분류와-보관)). 법령 근거는 2차 자료 기반이라 출시 전 확인 필요로 표시
- 2026-12-04 PG를 토스페이먼츠 + 이지페이(KICC) 테스트 환경으로 결정 ([ADR-0003](adr/0003-pg-integration.md), 사용자 선택). HTTP 클라이언트 OpenFeign, 서킷 브레이커 Resilience4j (사용자 선택)
  - 의존성: Spring Cloud 2026.0.0 (Boot 4.2 대응 릴리스 트레인, OpenFeign 5.1.0), `resilience4j-spring-boot4` 2.4.0
  - **예상과 다른 것**: `spring-cloud-starter-circuitbreaker-resilience4j`만 넣으면 `resilience4j-spring-boot4`는 버전 제약(c)으로만 잡히고 실제로 들어오지 않는다. 그러면 `resilience4j.circuitbreaker.instances.*` 설정이 적용되지 않는다. 또 Spring Cloud CircuitBreaker 추상화는 기본 1초 TimeLimiter를 끼운다 (PG 응답 대기 30초와 충돌). 그래서 추상화 없이 `resilience4j-spring-boot4`를 직접 쓰기로 함
  - 구현: 도메인 포트 `PaymentGateway`(빌링키 발급, 승인, 취소, 조회)와 결과 `PgResult`(Success / Declined / Unknown / NotSent), 토스·이지페이 Feign 어댑터, PG별 서킷 브레이커를 거는 `PgCallGuard`, PG 라우터
  - 테스트: WireMock으로 성공, 카드 거절(서킷 실패로 안 셈), 응답 시간 초과(Unknown), 5xx 반복 → 서킷 열림 → 이후 요청 미전송(NotSent, 실제 요청 4건만 도착), 이지페이 응답 위변조(Unknown), 취소 메시지 인증 값. 13개 통과. 실제 테스트 환경 호출(`PgSandboxTest`)은 키가 없어 skip
  - 테스트 키: 토스 자동결제 테스트 키는 문서에 공개 키가 없고 개발자센터 가입 후 발급. 이지페이 테스트 MID 발급 페이지는 자동발급 방지 문자 입력이 있어 사용자가 직접 발급해야 함

### 설계 리뷰 질문 ✋

1. kotlin-spring 플러그인을 빼면 `@Transactional` 서비스는 어떻게 되는가? 왜 예외가 나지 않을 수 있는가?
2. 엔티티에 JPA 어노테이션을 붙여 도메인 모델로 바로 쓰면 포기하는 것은 무엇인가? 이게 문제가 되는 시점은 언제인가?
3. 코드 가이드는 application 서비스가 엔티티 대신 `XxxResult`를 반환하게 한다. `open-in-view: false`와 이 규칙은 어떤 관계인가? 규칙을 어기면 어떤 예외가 언제 나는가?
4. 모듈 경계(컴파일러) 대신 패키지 규칙(리뷰)으로 레이어를 지키기로 했다. 어떤 일이 반복되면 다시 모듈을 나누거나 ArchUnit을 도입해야 하는가?
5. 텔레메트리 수집을 별도 앱으로 떼야 한다는 판단은 어떤 측정 결과가 나오면 내릴 수 있는가?

### 내 답

1.
2.
3.
4.
5.

### 피드백

### 새로 알게 된 것 / 아직 헷갈리는 것

---

## Phase 2

### 진행 로그

- 2026-12-05 결정 대기 항목 중 구현에 필요한 넷을 정함 (사용자 선택, 모두 잠정)
  - 개인정보 암호화: JPA `AttributeConverter`(autoApply) + AES-256-GCM, 블라인드 인덱스 HMAC-SHA256 → [ADR-0004](adr/0004-personal-data-encryption.md), [DIVE-02](deep-dive/DIVE-02-encrypted-attribute-converter.md)
  - 반납 → 결제: 커밋 후 이벤트 + 누락 스캔, 결과 모름: 주기 대사 배치 → [ADR-0005](adr/0005-payment-reliability.md)
  - 스키마: Flyway + `ddl-auto: validate` (도구 선택이라 ADR 없음)
- 2026-12-05 구현 순서와 커밋: 공통 기반 → 암호화 → 가입 → 면허 → 카드 등록 → 기기 → 요금·대여·반납 → 결제. 테스트 83개(PG 키가 필요한 2개 skip)
- 2026-12-05 **예상과 다른 것** 암호화 컨버터에 `@Immutable`이 없으면 엔티티를 읽기만 해도 복호화가 두 배가 된다. 엔티티 1건(암호화 필드 4개) 읽고 flush: `decrypt` 4회 → 8회 (`EncryptedConverterTest`). Hibernate가 가변 타입의 스냅샷을 컨버터 왕복으로 깊은 복사하기 때문
- 2026-12-05 **트러블슈팅** 통합 테스트의 `TRUNCATE`가 간헐적으로 교착(deadlock)으로 실패
  - 증상: `RentalApiTest`의 `@BeforeEach`에서 `PessimisticLockingFailureException: deadlock detected`
  - 원인: 앞 테스트의 반납이 시작한 비동기 결제(`@Async`)가 아직 대여·결제 행을 쓰는 중에 다음 테스트가 TRUNCATE를 실행
  - 해결: 데이터를 비우기 전에 `applicationTaskExecutor`의 활성 스레드와 큐가 빌 때까지 기다린다 (`ApiTestSupport`). 이후 전체 테스트 3회 연속 통과
- 2026-12-05 코드 규칙 추가·변경 (사용자 결정 포함)
  - **top-level 타입 하나에 파일 하나** (사용자 결정). 여러 타입을 한 파일에 둘 수 있는 것은 VO, DTO, 테스트 코드뿐. 어댑터 파일에 JpaRepository를 함께 두었던 것을 사용자가 지적해 분리
  - presentation은 도메인 enum을 import하지 않는다. 문자열로 주고받고 application이 도메인 타입으로 바꾼다 (첫 구현에서 presentation이 `TermsType`을 import해 레이어 규칙을 어겼던 것을 고침)
  - 엔티티 프로퍼티는 `private set` 대신 `protected set` (kotlin-allopen이 엔티티를 open으로 만들어 private setter를 쓸 수 없다)
  - **DTO는 접미사별 컨테이너 안 nested로** (사용자 결정). `XxxDtos.kt` 대신 도메인 패키지마다 `XxxCommand`·`XxxResult`·`XxxRequest`·`XxxResponse` 컨테이너(`class ... private constructor()`)를 두고 안쪽 이름은 짧게(`DeviceCommand.Register`, `DeviceResult.Nearby`). 엔티티와 이름이 겹치는 카드 결과는 `MemberResult.Card`로 피함. 외부 API·도메인 포트의 요청·응답 타입은 대상에서 뺌
  - **API 경로는 `/api/v1/...`, 컨트롤러마다 Swagger 문서 인터페이스 `XxxApiSpec`** (사용자 결정). springdoc-openapi 3.2.1 (Spring Boot 4.2.0 기준 빌드). 문서 어노테이션은 인터페이스에만, Spring MVC 어노테이션은 구현에만. `@CurrentMemberId`는 springdoc이 쿼리 파라미터로 잘못 문서화해서, 문서에서 빼고 `X-Member-Id` 헤더를 공통으로 붙임. 주변 조회의 쿼리 파라미터 제약은 인터페이스와 충돌(Bean Validation: 구현이 파라미터 제약 추가 금지, 명세 근거·미재현)해서 `DeviceRequest.Nearby` 객체로 옮김
  - **예상과 다른 것** `@ApiResponse`에 content를 적지 않은 오류 응답에 springdoc이 메서드 반환 타입(`*/*`)을 채워 넣어, 오류 응답이 성공 응답 스키마로 문서화됐다. 4xx·5xx는 항상 `ErrorResponse`로 덮어쓰도록 고침 (`OpenApiDocsTest`로 확인)
- 2026-12-05 설계 문서에 없던 것을 추가
  - `PaymentMethodRegistration`: 카드 등록 시작 때 서버가 주문 번호·구매자 키를 발급해 저장. 완료 요청은 이 ID만 받아, 앱이 키를 직접 보내는 위조와 다른 회원의 등록 완료를 막는다
  - `PgTransaction.orderId`: 재결제마다 주문 번호를 새로 발급하므로, 대사 때 원래 요청의 주문 번호로 조회하려고 요청별로 남긴다
  - `GET /members/me` (마스킹 값 확인용)
- 2026-12-05 일부러 넣지 않은 것: 같은 기기 동시 대여 방지(락·부분 unique 인덱스). Phase 3에서 동시 요청으로 실제로 깨지는지 먼저 확인
- 2026-12-05 미검증·남은 일
  - 이지페이 등록창(`/api/ep9/trades/webpay`) 요청 형식: KICC 문서 기준으로 썼고 테스트 MID로 실제 호출해 확인 필요
  - PG 쪽 빌링키 삭제 API 연동 (카드 삭제 시 우리 DB에서는 파기함)
  - 토스에서 거절된 `orderId` 재사용 가능 여부 (재사용하지 않도록 구현했으나 PG 동작은 미확인)
  - 대사 경로 금액 불일치 망취소, 결과 모름 취소 대사
  - 위치 보고 보존 기간(6개월) 처리, 본인확인·면허 진위확인 실제 기관 연동
- 2026-12-05 **설계 리뷰: 트랜잭션을 나눈 뒤 중간·마지막 단계가 실패하면?**
  - 질문(사용자): `TransactionRunner`로 나눠도 결국 실패하면 롤백해야 하지 않나?
  - 정리: 블록 하나 안에서는 자동 롤백된다. 이미 커밋된 앞 구간과 PG 승인은 롤백 대상이 아니다. 되돌리려면 반대 동작(보상, 망취소)을 따로 실행해야 한다. 트랜잭션을 나누면 불일치가 새로 생기는 게 아니다. 하나로 묶었을 때 롤백 뒤에 숨어 있던 불일치가 `IN_PROGRESS`·`UNKNOWN` 상태로 드러나는 것이다. 승인 직후 프로세스가 죽으면 catch 블록도 실행되지 않으므로, 대사 배치만이 그 결제를 발견할 수 있다
  - 후속 질문: 승인 후 DB 반영이 실패하면 정방향(조회로 확정)과 역방향(망취소) 중 무엇인가?
  - 답(사용자): PG를 조회해서 맞추는 게 맞다. 다만 검증해서 값이 다르거나 실패한 건은 취소해서 되돌리는 로직이 필요하다
  - 피드백: 맞다. 대여 요금은 받아야 할 돈이라 기본은 정방향이다. 역방향은 승인 결과를 믿을 수 없을 때(금액 불일치)만 쓴다. 응답 위변조는 승인 여부를 모르는 것이므로 취소가 아니라 조회 대상이다. 설계 문서가 "금액 불일치·DB 반영 실패"를 둘 다 망취소로 묶고 있던 것을 나눔 → [기능 MVP 설계 3.3 "승인 후 실패 처리"](03-mvp-design.md#33-결제), [ADR-0005](adr/0005-payment-reliability.md) 결과 절 갱신
  - **예상과 다른 것**: 현재 코드는 결정과 반대다. `PaymentService.recordApproval`은 결과 반영이 실패하면 바로 망취소(`emergencyCancel`)하고, `PaymentReconcileService`는 조회 결과 금액 불일치를 `FAILED`로만 두며, 망취소 실패는 로그만 남긴다. 코드 반영 대기
- 2026-12-05 경쟁 서비스 분석 → [경쟁 서비스 분석](service/competitor-analysis.md). 결제는 나중으로 미루고, 결제 없이 의미 있는 기능을 먼저 구현하기로 함 (사용자 결정). 순서: 지오펜스 → 쿠폰·초대 → 기기 잠금 해제·잠금 명령 → 운영 작업·고장 신고
- 2026-12-05 지오펜스 + 반납 구역 검증 구현 → [ADR-0006](adr/0006-geofence-storage-and-containment.md), [DIVE-03](deep-dive/DIVE-03-point-in-polygon.md)
  - 결정 (사용자 선택): 다각형은 JSON 텍스트 컬럼 + bbox 컬럼, 포함 판정은 직접 구현한 ray casting. PostGIS·JTS는 P4 측정 후 비교 후보
  - 경계선 위는 구역 안. GPS 완충은 아직 없음
  - 위치 보고 시 감속·운행 금지 진입 판정은 기기 명령 기능과 함께 하기로 미룸
  - **예상과 다른 것** 감속 구역 제한 속도 누락을 도메인 `require`로 검사했더니 400이 아니라 500이 나왔다. 전역 예외 처리기는 `IllegalArgumentException`을 처리하지 않는다. 사용자 입력에서 오는 규칙 위반은 `WhikException`으로 던지도록 고치고 코드 가이드 2장에 기준을 추가
- 2026-12-05 쿠폰·친구 초대 구현 → [ADR-0007](adr/0007-coupon-redemption-and-issuance.md), [DIVE-04](deep-dive/DIVE-04-coupon-issuance-consistency.md)
  - 결정 (사용자 선택): 대여 시작 때 쿠폰 선택 → 반납 때 할인, 선착순 수량은 대책 없이 시작(Phase 3에서 초과 발급 재현 후 비교), 초대 보상은 피초대자 첫 대여 반납 때, 할인 방식 4종(정액·정률·잠금 해제 무료·주행 N분 무료)
  - 회원당 한도는 발급 순번 + (정책, 회원, 순번) unique 제약으로 동시 요청도 막는다. `(정책, 회원)` unique로는 "회원당 N장"을 표현할 수 없어서 순번을 둠
  - 요금에 할인 항목(`fare_discount`) 추가. 전액 할인이면 결제 금액 0원이라 PG를 부르지 않고 승인으로 끝난다 (기존 `Payment.create` 규칙)
  - **트러블슈팅** 결제 누락 스캔 테스트가 실패: 테스트가 SQL로 직접 넣는 대여에 새 컬럼 `fare_discount`가 빠져 요금 항목 중 할인만 null → 결제가 시작되지 않음. 테스트 INSERT를 스키마에 맞춤 (운영 데이터는 마이그레이션이 0으로 채움)
  - **예상과 다른 것** DIVE를 쓰다가 내 코드의 결함을 발견: 환영 쿠폰 발급이 `runCatching`으로 DB 오류까지 삼키고 있었다. DB 오류는 트랜잭션을 rollback-only로 만들어, 커밋 때 다른 쿠폰 발급까지 롤백된다. 도메인 예외만 잡도록 고침
- 2026-12-05 기기 잠금 해제·잠금·속도 제한 명령 구현 → [ADR-0008](adr/0008-device-command-delivery.md), [DIVE-05](deep-dive/DIVE-05-device-command-delivery.md)
  - 결정 (사용자 선택): 명령은 기기가 폴링으로 가져감(MQTT는 Phase 3 측정 후 비교), 과금은 잠금 해제 응답 시각부터, 반납은 요청 때 확정하고 잠금은 뒤따름, 감속 구역 명령 포함
  - 대여 상태에 UNLOCKING·CANCELED 추가, 요청 시각(`requested_at`)과 과금 시작 시각(`started_at`) 분리
  - 명령 결과를 대여·기기·쿠폰에 반영하는 규칙은 정책 object `CommandCompletion`
  - **트러블슈팅** 잠금 실패 테스트에서 같은 회원이 반납 직후 다시 빌리지 못함: PG 응답을 흉내 내지 않아 반납 결제가 거절 → 미납(`UNPAID_RENTAL_EXISTS`). 테스트를 다른 회원으로 바꿈. 반납 후 결제가 비동기라 "반납 직후 다음 대여"가 결제 결과에 달려 있다는 점을 다시 확인
  - **예상과 다른 것** 기기 응답과 시간 초과 배치가 같은 명령을 동시에 처리하면 대여가 ACTIVE·CANCELED 중 커밋 순서대로 남는다. 배치를 넣으며 설계로 만든 경합이라 결제와 같은 기준으로 `@Version` 추가, 충돌은 409 `CONCURRENT_UPDATE` (동시 실행 테스트는 미검증)
  - 이름 충돌: application 입력 컨테이너 `DeviceCommand`와 엔티티 `domain.command.DeviceCommand`. 지금은 import 충돌을 피해 두고, 다시 부딪히면 엔티티 이름 변경 검토
- 2026-12-05 운영 작업 + 고장 신고 구현 → [ADR-0009](adr/0009-operation-task-generation.md), [DIVE-06](deep-dive/DIVE-06-task-generation-batch-vs-event.md)
  - 결정 (사용자 선택): 작업 생성은 1분 주기 배치(고장 신고만 즉시), 중복은 확인 후 생성만(P6에서 재현 후 비교), 대여 중 고장 신고는 요금 전액 면제
  - 대여에 종료 이유(`end_reason`: RETURNED / FAULT), 기기에 마지막 대여 종료 시각(`idle_since`) 추가
  - 고장 종료·작업 완료·작업 생성 규칙은 도메인 정책 object(`FaultReporting`, `TaskCompletion`, `TaskGenerationPolicy`)
  - 결제 없이 의미 있는 기능 4개(지오펜스, 쿠폰·초대, 기기 명령, 운영 작업) 완료. 테스트 136개 (PG 키 필요한 2개 skip)
- 2026-12-05 Phase 3에서 재현할 것으로 남긴 동시성·성능 문제 (모두 "작게 시작" 원칙으로 일부러 대책 없이 둠)
  - P2 같은 기기 동시 대여, 같은 쿠폰 동시 묶기, 진행 중 대여 1건 제한의 동시 요청
  - 쿠폰 선착순 초과 발급 (DIVE-04)
  - 운영 작업 중복 생성 (DIVE-06)
  - 위치 보고마다 감속 구역 판정 (P4), 기기 명령 폴링 부하 (P3, DIVE-05)

- 2026-12-05 남은 기능 5개 구현 (경쟁 서비스 분석 우선순위 6~8) → [ADR-0010](adr/0010-withdrawal-and-data-retention.md)·[DIVE-07](deep-dive/DIVE-07-data-erasure-and-retention.md), [ADR-0011](adr/0011-fare-extensions.md)·[DIVE-08](deep-dive/DIVE-08-per-minute-rates-and-discount-order.md), [ADR-0012](adr/0012-usage-policies.md)
  - 탈퇴·파기 (사용자 선택): CI 블라인드 인덱스만 30일 보관, 미납·진행 중 대여가 있으면 탈퇴 거절. 본인인증·면허는 행 삭제, 카드는 값 비우기, 회원은 상태만 WITHDRAWN. 위치 보고 180일 보존 기한 배치(매일 03:30 KST)
  - 패널티·이용 정지 (사용자 선택): 90일 안 3회 → 30일 정지, 패널티 요금은 기록만(청구 대기). 정지 해제는 배치 없이 시각으로 판단
  - 운행 금지 구역 (사용자 선택): 들어가면 경고, 30초 넘게 머물면 5km/h 감속, 나오면 원래 속도. 위반 기록은 반납 때 닫음
  - 예약·일시정지 (사용자 선택): 예약 10분 무료·회원당 하나, 일시정지는 정지 시작 후 15분까지 절반 요금. 요금 계산을 "분마다 요율을 정해 합하기"로 바꿈 (할인 없을 때는 기존 공식과 같은 값, 기존 테스트로 확인)
  - 이용권 (사용자 선택): 관리자 지급만, 이용권 먼저 남은 금액에 쿠폰
  - **예상과 다른 것** 예약한 기기가 아닌 다른 기기를 빌릴 때 지난 예약을 그 자리에서 만료 상태로 바꿨더니, 만료 배치가 그 예약을 찾지 못해 예약됐던 기기가 계속 RESERVED로 남았다. 그 자리에서는 같은 기기의 예약만 만료시키고 나머지는 배치에 맡김 (`RentalStart`)
  - **예상과 다른 것** 이용권으로 잠금 해제가 이미 무료인데 "잠금 해제 무료" 쿠폰이 1,000원을 또 깎았다(주행 요금에서). 쿠폰 기준 금액을 "이용권 뒤 남은 금액"으로 바꿔도 총액 상한에 걸리지 않아 막지 못했다. 이용권이 깎은 항목을 항목별로(`ItemDiscount`) 쿠폰에 넘겨 해결 (DIVE-08 3.3)
  - **예상과 다른 것** 기획서의 심야 할증은 00~05시, 구현은 22~06시다. 어느 쪽이 맞는지 정리 필요 (DIVE-08 4절)
  - 테스트 161개 (PG 키가 필요한 2개 skip), 3회 연속 통과
- 2026-12-05 암호화 방식 비교 → [EXP-01](experiments/EXP-01-encryption-strategy.md), ADR-0004 채택
  - 측정 실험은 `@Tag("experiment")`로 일반 빌드에서 빼고 `./gradlew :apps:api:experiment`로만 돌린다
  - 회원 1,000명 마스킹 이름 목록: 컨버터 18~21ms, 명시적 복호화(이름만) 7~8ms (중앙값, 3회). 컨버터 유지
  - **예상과 다른 것** 차이의 절반만 복호화 횟수로 설명된다(복호화만 잰 차이 6~7ms). 나머지는 읽는 컬럼 수·객체 생성으로 추정하지만, 실험이 두 변수를 함께 바꿔 분리하지 못했다
  - **트러블슈팅** 실험용 읽기 전용 엔티티(`RawIdentityRow`)를 테스트 소스에 넣자 일반 테스트 107개가 실패
    - 증상: 첫 컨텍스트 로딩 실패 후 나머지 테스트는 "ApplicationContext failure threshold exceeded"
    - 원인: 테스트 클래스패스의 엔티티도 모든 테스트 컨텍스트에서 스캔된다. 같은 테이블 `member_id`를 기존 엔티티는 논리 이름 `memberId`, 새 엔티티는 `@Column(name = "member_id")`로 매핑해 `DuplicateMappingException`
    - 해결: 같은 논리 이름으로 매핑. 실험용 엔티티가 일반 테스트에도 영향을 준다는 점을 주석에 남김

- 2026-12-05 Phase 3 측정 준비 문서 추가 (사용자 요청: 테스트 때 메모리 덤프, 실제 사용자 분석, 모니터링 도구 캡처를 하고 싶음)
  - [모니터링·진단 가이드](04-observability-guide.md): 문제별 탐지 지표·기준값(가정)·원인 좁히기·재현 방법·캡처 체크리스트, 정합성 감시 쿼리 10종(현재 스키마 기준), 알림 초안, 캡처 규칙
  - [메모리 분석 가이드](05-memory-analysis-guide.md): 수집·분석 방법과 재현할 메모리 가설 M1 ~ M6
  - [사용자 분석 계획](service/user-analytics.md): 데이터 출처를 실데이터(따릉이)·실사용 테스트·공개 리뷰·시뮬레이터로 나누고, 이용자에 대한 결론은 앞의 셋에서만 낸다
  - 진단 기록 DIAG 문서 종류와 템플릿 추가
  - 놓친 문제 P10 ~ P15 추가 ([문제 정의서 6장](01-problem-definition.md#6-추가로-볼-문제-p10--p15)): 스케줄러·비동기, 기기 데이터 품질·위조, 데이터 수명주기, 과부하 보호, 무중단 배포, 어뷰징. 인텔리전스에 모델 운영 모니터링 추가
  - 문서를 쓰며 코드에서 확인한 것 (모두 미검증 가설, Phase 3에서 확인): 스케줄러·`@Async` 실행기 설정이 없어 Spring Boot 기본값(스케줄러 스레드 1개, 실행기 대기열 무제한)으로 돌 수 있다. 기기 보고·명령 API에 기기 인증이 없다

- 2026-12-06 결제 정방향 복구 코드 반영 + 결과 모름 취소 대사 (설계 리뷰 2·3·5번 피드백 반영, 사용자 승인) → [기능 MVP 설계 3.3 "승인 후 실패 처리"](03-mvp-design.md#33-결제), [ADR-0005](adr/0005-payment-reliability.md) "구현"
  - 결과 반영 실패 시 즉시 망취소(`emergencyCancel`) 삭제. 로그만 남기고 예외를 다시 던진다. 결제 `IN_PROGRESS`·요청 기록 `REQUESTED`가 남고 기존 대사(2분 뒤 원래 주문 번호로 조회)가 `APPROVED`로 확정
  - 대사 조회 결과 금액 불일치도 망취소. 망취소 보내기·기록은 `NetCancelSender`(application 보조 컴포넌트)로 빼서 승인 응답 경로와 같이 쓴다. 보조 컴포넌트가 결과 저장 트랜잭션을 직접 여는 것은 기존 2장 기준("트랜잭션은 부르는 서비스의 것")의 예외라 코드 가이드 2장에 행을 추가함 (사용자 확인 필요)
  - 결과 모름 취소 대사 `reconcileUnknownCancels`: 대상은 `UNKNOWN` 취소와 2분 넘게 `REQUESTED`인 취소. 포트 `PaymentGateway.inquireCancel` 추가, 판단은 `Payment.applyCancelInquiryResult`. 취소를 다시 보내지 않는다. 조회용 인덱스 `ix_pg_transactions_type_status`(V17)
  - PG별 조회 방법 (문서 확인): 토스는 결제 조회의 `balanceAmount`만 쓴다. `cancels[]`의 `transactionKey`는 토스가 발급해 우리는 모르고, `cancelRequestId`는 비동기 결제 전용이라 빌링 결제는 null이라 맞춰 볼 값이 없다. 같은 `Idempotency-Key` 재전송은 조회가 아니다(첫 요청이 도착하지 않았으면 실제 취소가 된다). 이지페이는 거래 상태 조회가 취소 요청도 대상으로 한다(취소 요청의 `shopTransactionId` + 요청 날짜). "거래 없음" 응답 코드는 문서에 없어 "반영됨"만 확정한다
  - 판단을 보수적으로 둔 이유: 남은 금액 비교는 "결과 모르는 취소가 하나뿐"이고 "조회하는 사이 우리 잔액이 그대로"일 때만 성립한다. 둘 중 하나라도 아니면 PG 남은 금액이 어느 취소, 어느 시점을 반영한 값인지 알 수 없다. 조회 전 잔액을 `CancelInquiryAttempt.balanceAtInquiry`에 담아 반영 때 비교한다
  - 테스트: 결과 반영 실패를 흉내 내려고 테스트에서 `payments`에 "APPROVED로 바꾸는 UPDATE면 예외" 트리거를 걸었다. 목·스파이로 저장소를 바꾸면 Spring 컨텍스트가 하나 더 뜨고, 실제 DB 장애와 가까운 쪽이 트리거라서 골랐다. 망취소 호출 0회(WireMock verify)와 대사 후 `APPROVED`·대여 `PAID` 확인
  - **예상과 다른 것** 기존 코드에 숨어 있던 상태 오류: 취소 A가 결과 모름(예약 유지)인 동안 남은 금액 전부를 취소 B가 성공하면 잔액 0 → `CANCELED`가 된다. 그 뒤 A가 거절·미전송으로 예약을 되돌리면 잔액은 남는데 상태는 `CANCELED`로 남았다. 예약을 되돌릴 때 `CANCELED`면 `PARTIAL_CANCELED`로 고침 (`PaymentTest`)
  - **예상과 다른 것** 삭제한 `emergencyCancel`은 `PgTransaction`을 남기지 않고 새 키로 취소를 보냈다. "보내기 전에 먼저 저장" 원칙의 예외였고, 그 취소가 결과 모름이면 어디에도 흔적이 없었다
  - 남은 것: 결과 모르는 망취소 대사(로그로 수동 확인 유지), 이지페이 조회 응답 형식과 "거래 없음" 코드를 테스트 MID로 확인, 계속 확정되지 않는 건이 배치 크기(100)를 넘으면 새 건이 밀리는 문제
  - 테스트 161개 → 182개 (도메인 11, 게이트웨이 4, API 6 추가. PG 키가 필요한 2개 skip), `./gradlew build` 통과

### 설계 리뷰 질문 ✋

1. 반납 트랜잭션 안에서 바로 결제(PG 호출)까지 하면 어떤 일이 생기는가? 커넥션 풀 크기 10, PG 응답 30초일 때 동시 반납 20건이면?
2. `@TransactionalEventListener(AFTER_COMMIT)`만으로는 왜 결제 누락을 막을 수 없는가? 누락 스캔이 그 구멍을 메우면서 새로 만든 위험은 무엇이고, 무엇으로 막았는가?
3. PG 결과가 "응답 시간 초과"일 때 같은 요청을 다시 보내면 안 되는 이유는? 반대로 "서킷 열림"이면 다시 보내도 되는 이유는?
4. 랜덤 IV로 암호화한 휴대폰 번호 컬럼으로는 왜 회원을 찾을 수 없는가? 블라인드 인덱스를 키 없는 SHA-256으로 만들면 무엇이 문제인가?
5. 취소할 때 PG 응답을 받기 전에 잔액을 먼저 줄이는 이유는? 응답이 "결과 모름"이면 왜 되돌리지 않는가?
6. `RentService`는 같은 기기 동시 대여를 막지 않는다. 어떤 실험을 하면 이게 실제로 깨지는지 확인할 수 있고, 깨진다면 어떤 후보를 비교할 것인가?

### 내 답

1. PG 응답이 늦어지면 커넥션 풀이 10개에서 최대 개수까지 커넥션을 새로 만들며 부하가 생기고, 최대까지 맺은 뒤에는 요청이 기다리며 길어진다. 타임아웃이 나면 우리 쪽은 취소 처리됐거나 UNKNOWN인데, PG 승인을 취소하지 않았다면 돈은 빠져나갔지만 데이터는 없는 상태가 생긴다. 커밋 전까지 락을 잡고 있으니 락 경합이 생기고, 락 순서를 보장하지 않아 데드락도 생길 수 있다.
2. 병렬로 하기 때문에 거절되거나 예외가 발생하면 추적하기 어렵다. 스케줄러가 재처리할 수 있도록 처리되어 있지 않다면 유실될 수 있다. 서버가 죽거나 재배포될 때도 같다. 결제만 확인하는 로직이라면 크게 문제되지 않지만(PG가 멱등성을 보장한다는 가정), 멱등성을 보장하지 않는다면 이중 처리로 두 번 결제될 수 있다. 멱등 키에 유니크 처리가 있어야 자연스럽게 두 번 실행되는 것을 막을 수 있다.
3. Resilience4j는 응답 시간 초과의 타임아웃 종류를 두 개로 구분할 수 있는 걸로 아는데 정확히는 모른다. 서킷이 열렸다면 요청은 도달하지 못한다. 경로가 막혔기 때문이다. 서킷이 열렸다는 건 PG사에 장애가 발생했다는 것이고, 후처리가 불가능하기 때문인 것 같은데 정확히는 모르겠다.
4. 랜덤 IV면 같은 번호도 매번 암호문이 달라서 WHERE로 못 찾는다. (키 없는 SHA-256의 문제는) 정확히는 모른다.
5. 동시 취소를 막으려고 먼저 줄이는 것 같다. (결과 모름이면 왜 되돌리지 않는지는 답하지 못함)
6. 테스트 기능이나 부하 테스트 도구로 동시 요청을 보낼 수 있다. 최소 여러 번 테스트해서 검증해 봐야 한다. 응답 코드는 둘 다 정상으로 나올 것이라 DB에서 확인해야 한다. 유니크 제약으로 막을 수 있으나 정확히는 키를 봐야 한다.

### 피드백

**1번** (2026-12-06)

- 맞은 것: 커밋 전까지 행 락을 쥐어 경합이 생긴다. PG 타임아웃 뒤 돈은 나갔는데 기록이 없는 상태가 생긴다
- 틀린 것: 커넥션을 "최대까지 새로 만드는 부하"가 문제가 아니다. 풀 설정이 없으면 HikariCP 기본값은 `maximumPoolSize` 10, `minimumIdle`은 최대 크기와 같아서 풀이 처음부터 10개로 고정된다. 문제는 **10개가 PG를 기다리며 아무 일도 하지 않은 채 묶이는 것**이다 (PostgreSQL에서는 `idle in transaction` 세션)
  - 동시 반납 20건: 앞 10건이 커넥션을 최대 30초 쥐고, 11번째부터는 `connectionTimeout`(기본 30초)만큼 기다리다 `SQLTransientConnectionException`으로 실패할 수 있다 (추정, 미검증)
  - 빠진 것: **피해가 반납에서 끝나지 않는다.** 커넥션이 필요한 모든 API(대여, 주변 조회, 위치 보고)가 같은 풀을 기다린다. 외부 시스템 하나가 느려지면 서비스 전체가 멈춘다
  - 락과 풀은 서로를 키운다: 같은 기기의 위치 보고가 기기 행 락을 기다리는 동안에도 커넥션을 쥐고 있다
- 덜 짚은 것 (정합성): 이 경우의 핵심은 **PG 호출이 DB 트랜잭션에 들어오지 않는다**는 점이다 (롤백되지 않는다)
  - PG 응답 시간 초과로 예외가 나면 `@Transactional`이 **반납까지 롤백**한다. 이용자는 기기를 세웠는데 대여는 계속 진행 중이고, 요금이 계속 오르고, 기기는 `IN_USE`로 남는다
  - 결제 시도 기록(요청 키)도 같이 롤백되어, 나중에 PG에 조회해 맞출 근거가 사라진다. "결과 모름"을 대사할 수조차 없다
  - 카드 거절처럼 PG가 정상적으로 실패해도 반납이 실패한다. 결제 실패가 이용 종료를 막으면 안 된다 (미납으로 남기고 반납은 끝낸다)
  - 그래서 지금 설계는 반납 커밋 → 결제 요청 기록 커밋(`IN_PROGRESS`, 요청 키) → 트랜잭션 밖 PG 호출 → 결과 반영으로 나눴다
- 과한 것 (데드락): 데드락은 트랜잭션 둘이 락을 **서로 반대 순서로** 잡아야 생긴다. 트랜잭션이 길다고 데드락이 되는 것이 아니라 대기가 길어진다. 지금 코드에서 반납은 대여 → 기기 순으로 읽고 고치고, 위치 보고는 기기만 고친다. 둘 사이에 반대 순서가 있는지는 확인하지 않았다 (미검증). 긴 트랜잭션은 반대 순서가 있을 때 데드락이 날 창을 넓힌다. PostgreSQL은 `deadlock_timeout`(기본 1초) 뒤 순환을 찾아 한쪽을 실패시킨다
- Phase 3에서 확인할 것: PG 지연을 흉내 낸 상태에서 동시 반납 20건 + 다른 API 호출 → Hikari 대기 지표(`hikaricp.connections.pending`), `pg_stat_activity`의 `idle in transaction` 수

**2번** (2026-12-06)

- 맞은 것: 커밋 뒤 이벤트는 유실될 수 있다 (예외, 거절, 서버 종료, 재배포). 재처리가 없으면 그대로 사라진다. 누락 스캔과 겹치면 이중 결제 위험이 생긴다
- 보강 (왜 유실되는가): 커밋 뒤 이벤트는 **JVM 메모리에만 있다** (이벤트 객체 + `@Async` 실행기 큐). DB에는 "결제해야 함"이라는 기록이 없다
  - 정상 종료도 안전하지 않다. 종료 시 실행 중인 작업만 기다리고(await-termination 40초) 큐에서 대기 중인 작업은 버린다
  - `@Async` void 메서드의 예외는 호출자에게 전달되지 않고 로그만 남는다. 실패를 알아챌 곳이 없다
  - 리스너 자체의 함정도 있다 (EXP-02 C 조건)
  - 그래서 누락 스캔은 이벤트를 재전송하는 것이 아니라 **DB 상태(ENDED + 결제 없음 또는 READY)를 근거로 복구**한다. 업무 상태 자체를 아웃박스처럼 쓰는 방식이다
- 구체화 (언제 겹치는가): "겹친다"를 구체적인 경우로 나눠야 막는 방법이 보인다
  - 이벤트 결제와 스캔이 같은 대여를 동시에 집을 때. 평소에는 1분 유예 때문에 겹치지 않지만, 실행기 큐가 밀리면 겹친다 (EXP-02 D에서 마지막 묶음이 반납 후 약 50초에 시작)
  - 서버 2대에서 스캔이 동시에 돌 때
  - 재시도 중인 결제를 스캔이 다시 집을 때
  - "PG가 멱등성을 보장한다"는 가정은 **같은 키를 보낼 때만** 성립한다
- 틀린 것: 멱등 키에 유니크를 거는 것만으로는 두 번 실행을 막지 못한다. `beginApproval`은 호출할 때마다 새 키(`newKey()`)를 만들기 때문에, 두 스레드가 동시에 들어오면 키가 서로 다르다. 실제 방어는 세 겹이다
  - ① `payments.rental_id UNIQUE`: 대여 하나에 결제 하나
  - ② `Payment @Version` + `beginApproval`은 READY일 때만 IN_PROGRESS로 바꾼다. 두 번째 커밋은 버전 충돌로 실패해 PG를 부르지 않는다
  - ③ 결제마다 고정된 `orderId`(`payments.order_id UNIQUE`)와 PG 호출 전 요청 키 기록. "결과 모름"은 재전송하지 않고 그 키로 조회한다
  - 멱등 키의 역할은 "두 번 실행 막기"가 아니라 "**재전송할 때 같은 요청임을 증명**"하는 것이다. 누가 실행할지는 상태 전이 + 버전이 정하고, 유니크는 결과물이 두 개 생기지 않게 하는 마지막 방어선이다
- 확인한 것: 서킷 열림으로 NOT_SENT가 되면 상태가 READY로 돌아가 누락 스캔이 다시 집는다 (`Payment.applyApprovalResult`). EXP-02 D에서 남은 2~4건은 측정이 먼저 끝났기 때문이며, 스캔이 메우기까지 걸리는 시간은 측정하지 않았다
- 추가로 확인할 것 (미검증): 이벤트 결제와 스캔이 실제로 겹칠 때 낙관적 락 충돌이 로그·지표에 어떻게 남는지, 동시 실행 테스트로 재현

**3번** (2026-12-06)

- 코드의 분류 기준 (`PgCallGuard`): "요청이 PG에 도착했을 가능성이 있나?"
  - 서킷 열림(`CallNotPermittedException`), 연결 실패(`ConnectException`, `UnknownHostException`) → `NotSent`. 결제를 READY로 되돌리고 누락 스캔이 다시 보낸다
  - 응답 시간 초과(`InterruptedIOException`), PG 5xx → `Unknown`. UNKNOWN으로 두고 대사 배치가 주문번호로 조회해 확정한다
- 맞은 것: 서킷이 열리면 요청은 PG에 도달하지 않는다. 서킷 브레이커는 네트워크로 나가기 전에 막으므로 PG에 부작용이 없고, 다시 보내도 이중 결제가 생기지 않는다
- 틀린 것 1: **서킷 열림 ≠ PG 장애.** 서킷 열림은 우리 쪽이 최근 호출 결과로 내린 판단이다 (창 20건, 최소 10건, 실패율 50% 또는 10초 넘는 느린 호출 80%)
  - PG가 느리기만 해도 열린다. EXP-02 D에서 PG는 25초 늦게 정상 승인했는데 느린 호출로 서킷이 열렸다
  - 다시 보내도 되는 이유는 "후처리 불가"가 아니라 "**보내지 않아서 부작용이 없음**"이다. 후처리(누락 스캔 재시도)가 있어서 안전하게 미룰 수 있다
- 틀린 것 2: 타임아웃 두 종류는 Resilience4j가 아니라 **HTTP 클라이언트(Feign)의** connect-timeout(3초)·read-timeout(30초)이다
  - 연결 시간 초과: 요청 바이트가 나가지 않았다 → 재전송해도 안전하다
  - 응답 시간 초과: 보냈지만 응답이 없다 → PG가 이미 승인했을 수 있어 재전송하면 이중 결제가 된다
  - Resilience4j 서킷 브레이커는 호출을 끊지 않고 느린 호출로 기록만 한다. 시간 제한으로 끊는 TimeLimiter는 비동기 호출용 별도 모듈이며 지금 쓰지 않는다
- 응답 시간 초과 때 재전송하면 안 되는 이유: 두 번째 요청이 새 승인으로 처리될 수 있다 → 카드가 두 번 긁힌다. 그래서 UNKNOWN으로 두고, PG 호출 전에 기록한 주문번호·요청 키로 조회해 확정한다 (2번의 "멱등 키 = 같은 요청임을 증명")
- 코드에서 찾은 것 (미검증): Java의 연결 시간 초과는 보통 `SocketTimeoutException: Connect timed out`이고, 이는 `InterruptedIOException`의 하위 클래스다. 현재 분류로는 연결 시간 초과도 `Unknown`으로 갈 수 있다
  - 안전한 쪽으로 틀린 것이다 (이중 결제 위험 없음, 불필요한 조회 한 번)
  - Feign이 쓰는 클라이언트와 실제 예외 타입은 확인하지 않았다 → 테스트로 확인할 것

**4번** (2026-12-06)

- 맞은 것: `PersonalDataCipher`는 AES-GCM + 암호화마다 `SecureRandom` 새 IV → 같은 평문도 암호문이 매번 달라 `WHERE` 비교로 찾을 수 없다
- 보강: IV를 고정하면 검색은 되지만 같은 값이 같은 암호문이 되어 "같은 번호"라는 정보가 새고, GCM은 같은 키·IV 재사용 시 보안이 깨진다. 그래서 검색용 값(블라인드 인덱스)을 암호문과 따로 만든다
- 몰랐던 것 (키 없는 SHA-256): 휴대폰 번호는 010 뒤 8자리 = 10⁸(1억)개뿐이다. SHA-256은 빠른 해시라 GPU로 초당 수십억 번 계산된다고 알려져 있다(이 프로젝트에서 측정한 값 아님). DB가 유출되면 1억 개 해시 표를 만들어 찾아보면 끝이므로, 키 없는 해시는 유출 순간 평문과 같다. 주민등록번호·생년월일·우편번호처럼 경우의 수가 적은 값도 같다
- 우리 코드: `BlindIndexer`는 HMAC-SHA256, 키(`whik.crypto.blind-index-key`)는 DB 밖(환경변수)에 두고 암호화 키와 분리했다 → DB만 유출되면 표를 만들 수 없고, 한 키가 새도 다른 쪽은 유지
- 남는 한계: 블라인드 인덱스는 결정적이라 키 없이도 "같은 값을 가진 행끼리 같다"는 사실은 보인다(같은 번호 중복 가입 흔적). 키가 함께 유출되면 다시 1억 개 계산으로 풀린다 → 키 보관(저장소 밖)과 교체 계획이 중요

**5번** (2026-12-06)

- 맞은 것: `Payment.beginCancel`은 PG 호출 전에 잔액에서 취소 금액을 빼 예약한다. 응답 뒤에 줄이면 잔액 7천 원에 5천 원 취소 두 건이 모두 검사를 통과해 결제액보다 많이 환불될 수 있다. 먼저 줄이면 두 번째 건은 PG를 부르기 전에 거절된다
- 보강: 두 요청이 정말 동시에 7천을 읽는 경우는 예약만으로 못 막고 `@Version`(낙관적 락)이 두 번째 커밋을 실패시킨다. "먼저 줄이기 + 버전 검사"가 한 쌍
- 빠진 것: `applyCancelResult` — 성공은 상태 확정, 거절·미전송은 예약 잔액 되돌림(확실히 취소되지 않음), 결과 모름은 예약 유지. 결과 모름인데 되돌리면 PG에서 이미 취소된 돈을 다음 취소가 또 환불할 수 있다. 돈이 나가는 쪽은 최악을 가정한다(3번 "모르면 다시 보내지 않는다"와 같은 원칙)
- 코드 리뷰로 찾은 빈 곳(테스트 미확인): 결과 모름 취소를 확정하는 경로가 없다. `PaymentReconcileService.reconcileUnknown`은 APPROVAL 거래만 조회한다. 취소가 결과 모름이면 예약 잔액이 줄어든 채 남아, PG에서 실제 취소됐다면 상태가 CANCELED로 안 바뀌고, 취소되지 않았다면 이용자가 그 금액을 다시 취소할 수 없다. 코드 주석도 "확인 필요"로만 되어 있다 → Phase 2 남은 일 "결제 정방향 복구 코드 반영"에 "취소 결과 모름 대사"를 함께 넣을 것을 제안

**6번** (2026-12-06)

- 현재 코드 (코드 리뷰, 실험 미실시): `rentals`에 기기 기준 유니크가 없다(`ix_rentals_device`는 일반 인덱스). `Device`·`Rental`에 `@Version`도 없다. `RentService`는 읽기 → 대여 가능 판단 → 상태 변경·저장 순서라, 두 요청이 동시에 AVAILABLE을 읽으면 대여가 2건 생기고 이를 막는 장치가 없다
- 맞은 것: 테스트·부하 도구로 동시 요청을 보낸다. 여러 번 반복한다. 응답이 아니라 DB로 판정한다 (두 요청 모두 정상 응답이 나올 수 있다)
- 보강
  - (a) 출발선을 맞춘다. `CountDownLatch`/`CyclicBarrier`로 스레드를 모두 대기시킨 뒤 한 번에 풀어야 정말 동시에 들어간다. 그냥 스레드를 띄우면 앞 요청이 커밋한 뒤 뒤 요청이 읽어서 깨지지 않는 것처럼 보일 수 있다
  - (b) 한 번 통과는 증명이 아니다. N회 중 깨진 횟수 비율로 남긴다
  - (c) 판정 기준은 모니터링 가이드 6.1 "한 기기에 진행 중 대여 2건 이상"이다. 회원당 진행 중 대여 1건 제한도 같은 구조(읽고 판단하고 저장)라 6.2도 함께 본다
- 채울 것 (유니크의 키): `UNIQUE(device_id)`는 틀린 키다. 기기를 평생 한 번만 빌릴 수 있게 된다. 필요한 것은 진행 중 대여만 대상으로 하는 부분 유니크 인덱스다 (`CREATE UNIQUE INDEX ... ON rentals (device_id) WHERE status IN (진행 중 상태들)`). PostgreSQL은 부분 인덱스를 지원하고, MySQL은 없어서 생성 컬럼 등으로 우회해야 한다
- 깨지면 비교할 후보
  - 조건부 UPDATE (`... WHERE id = ? AND status = 'AVAILABLE'`, 영향 행 0이면 실패): 가볍다. 대신 JPA 변경 감지 밖에서 동작한다
  - 비관적 락 (`SELECT ... FOR UPDATE`): 확실하다. 대신 락을 쥔 채 다른 일을 하면 뒤 요청이 모두 기다린다 (EXP-02 교훈)
  - 낙관적 락 (`Device @Version`): 평소에는 비용이 없다. 인기 기기에 요청이 몰리면 실패·재시도가 늘어난다
  - 부분 유니크 인덱스: 최종 방어선이다. 단독으로 쓰면 실패가 예외로만 드러난다
  - Redis 분산 락: DB로 막을 수 있으면 저장소를 추가할 이유가 약하다
  - 멱등 키: 같은 사용자의 중복 요청(더블 탭, 재전송)용이다. 다른 사용자끼리의 경쟁은 못 막는다
  - 비교는 실험으로 깨지는 것을 확인한 뒤에 한다 (프로젝트 원칙: 문제를 만나면 개선)
- Phase 2 설계 리뷰 질문 6개 답·피드백 완료

### 새로 알게 된 것 / 아직 헷갈리는 것

- `TransactionRunner`는 `TransactionTemplate`(프로그래밍 방식 트랜잭션)을 감싼 것이다. `@Transactional`은 프록시 기반이라 같은 클래스 안 호출(self-invocation)로는 구간을 나눌 수 없다. 함정: 호출하는 쪽에 `@Transactional`이 있으면 기본 전파 `REQUIRED` 때문에 바깥 트랜잭션에 합류해서 나눈 의미가 사라진다
- Kotlin `companion object`는 static이 아니라 클래스에 하나 붙은 싱글턴 객체다. 접근 제한자를 안 쓰면 기본이 `public`이다 (Java는 package-private). `const val`만 바깥 클래스의 `static final` 필드가 되고, 나머지는 `Companion` 객체의 멤버다

---

## Phase 3

### 진행 로그

- 2026-12-06 **관측 기반 앞당김** (Phase 2 리뷰 1번 → 커넥션 풀 고갈 재현을 위해)
  - 배경: 리뷰 1번 피드백의 "PG 호출을 DB 트랜잭션 안에 두면 커넥션 풀이 PG 응답을 기다리며 묶인다"는 아직 추정이다. 재현해서 Hikari·Tomcat·JVM·PostgreSQL 지표로 확인하려면 관측 기반이 먼저 있어야 한다. 이번 작업은 기반까지이고, 재현 실험은 다음 작업이다
  - 추가한 것
    - 앱: Actuator, `spring-boot-starter-opentelemetry`(Micrometer 지표·트레이스를 OTLP로), Logback `OpenTelemetryAppender`(`opentelemetry-logback-appender-1.0` 2.34.0-alpha, 로그를 OTLP로), `feign-micrometer`(PG 호출 지표·스팬)
    - 설정: Hikari 풀 이름 `whik-main`, Tomcat MBean 레지스트리 켬(`tomcat.threads.*`), 지표 내보내기 주기 5초, `http.server.requests`·`http.client.requests`·`hikaricp.connections.acquire` 히스토그램, 샘플링 1.0(로컬·측정용). Actuator는 `health, info, metrics, threaddump`만 노출하고 `heapdump`는 노출하지 않는다 (힙에 복호화된 개인정보가 있다)
    - 로컬 인프라(compose): `grafana/otel-lgtm:0.42.0`(수집기 + Prometheus + Tempo + Loki + Pyroscope + Grafana), `postgres-exporter v0.21.1`. 수집기 설정(`infra/observability/otelcol-config.yaml`)은 이미지 기본값에 postgres-exporter 1초 수집만 더했다
    - 테스트: OTLP 내보내기를 끈다 (`management.otlp.metrics.export.enabled`, `management.tracing.export.otlp.enabled`, `management.logging.export.otlp.enabled`). Boot 4에서 `management.otlp.tracing.export.enabled`·`management.otlp.logging.export.enabled`는 deprecated(level error)라 새 키를 쓴다
  - 도구 선택 (잠정, 정식 ADR은 나중에 [모니터링·진단 가이드 3장](04-observability-guide.md#3-도구-후보) 후보와 함께 쓴다)
    - `grafana/otel-lgtm`: 지표·트레이스·로그·프로파일을 컨테이너 하나로 받고, 앱은 OTLP 하나로 내보낸다. Spring Boot가 compose의 이 이미지를 알아보고 OTLP 주소를 자동으로 잡는다
    - Pinpoint를 고르지 않은 이유: pinpoint-docker 저장소가 2026-10-30 기준 archived, HBase·Pinot·Kafka 등 구성이 무겁고, 에이전트 지원 범위에 Spring Boot 4.2가 없다
    - 국내 채용 공고 표본에서는 Prometheus + Grafana가 가장 자주 보였다 (표본과 수치는 ADR에서 정리)
  - 연결 확인 (bootRun + curl로 트래픽을 만들고 각 백엔드 HTTP API로 조회)
    - Prometheus: Hikari, Tomcat 스레드, HTTP 서버·클라이언트 히스토그램, JVM 메모리·GC·스레드 상태, postgres-exporter 지표가 들어온다. OTLP → Prometheus 변환에서 이름에 단위가 붙는다 (타이머는 `_milliseconds`, 카운터는 `_total`)
    - Tempo: HTTP 서버 스팬(`http get /api/v1/...`), 스케줄러 스팬(`task paymentScheduler.reconcileUnknown` 등), Feign 클라이언트 스팬(`HTTP POST`, 서버 스팬의 자식)이 남는다. **SQL(JDBC) 스팬은 없다** (기본 계측에 없음). 필요해지면 그때 후보를 비교한다
    - Loki: 앱 로그가 `service_name="whik-api"`로 들어오고, 요청 안에서 찍힌 로그에는 `trace_id`·`span_id`가 붙는다 (Tempo 트레이스와 같은 ID인 것을 확인). 기동 초반(SDK 연결 전) 로그도 들어온다
    - Pyroscope: 프로파일러 에이전트를 붙이지 않아 비어 있다
  - 대시보드에 쓸 지표 이름 (Prometheus 기준)
    - 커넥션 풀: `hikaricp_connections_pending`, `hikaricp_connections_active`, `hikaricp_connections_idle`, `hikaricp_connections_max`, `hikaricp_connections_timeout_total`, `hikaricp_connections_acquire_milliseconds_bucket`, `hikaricp_connections_usage_milliseconds_bucket` (태그 `pool="whik-main"`)
    - 요청 스레드: `tomcat_threads_busy`, `tomcat_threads_current`, `tomcat_threads_config_max` (태그 `name="http-nio-8080"`)
    - API 지연: `http_server_requests_milliseconds_bucket` (태그 `uri`, `method`, `status`, `outcome`), PG 호출: `http_client_requests_milliseconds_bucket` (태그 `clientName`, `http_url`, `http_status_code`)
    - JVM: `jvm_threads_states` (태그 `state`), `jvm_memory_used_bytes` (태그 `area`, `id`), `jvm_gc_pause_milliseconds_bucket`
    - PostgreSQL: `pg_stat_activity_count` (태그 `state`, 앱 세션은 `application_name="whik-api"`), `pg_stat_activity_max_tx_duration`, `pg_locks_count` (태그 `mode`)
  - **트러블슈팅** bootRun이 compose 파일을 찾지 못함
    - 증상: `./gradlew :apps:api:bootRun`이 `No Docker Compose file found in directory ...\apps\api\.`로 기동 실패
    - 원인: bootRun의 작업 디렉터리는 모듈 디렉터리(`apps/api`)이고, Spring Boot Docker Compose 지원은 작업 디렉터리에서 compose 파일을 찾는다. `compose.yaml`은 루트에 있다
    - 해결: `tasks.bootRun`에서 `spring.docker.compose.file` 시스템 프로퍼티로 루트 `compose.yaml` 절대 경로를 넘긴다
  - **트러블슈팅** PG 호출(OpenFeign)의 지표·스팬이 없음
    - 증상: 카드 등록 완료로 PG를 호출해도 `http_client_requests_*`가 없고, 트레이스에 클라이언트 스팬이 없다
    - 원인: Spring Cloud OpenFeign의 Micrometer 연결(`FeignClientsConfiguration.MicrometerConfiguration`)은 `feign-micrometer`가 클래스패스에 있어야 켜진다. `spring.cloud.openfeign.micrometer.enabled`(기본 true)만으로는 켜지지 않고, 스타터에 이 의존성이 없다
    - 해결: `io.github.openfeign:feign-micrometer` 추가 (버전은 Spring Cloud BOM, 13.17). 토스 주소를 로컬 가짜 PG로 바꿔 확인: 지표가 생기고, 서버 스팬 아래 클라이언트 스팬이 남고, 가짜 PG가 받은 요청에 `traceparent` 헤더가 있다
    - 확인한 것: `http_url` 태그와 스팬 속성은 값이 채워지기 전의 템플릿 URL(`MethodMetadata.template().url()`)이라 `/v1/billing/{billingKey}`의 빌링키가 들어가지 않는다 (feign-micrometer 바이트코드로 확인. 빌링 승인 경로를 실제로 호출해 보지는 않았다, 미검증)
  - **트러블슈팅** Git Bash에서 실행하면 간헐적으로 기동 실패 (`Illegal base64 character 3a`)
    - 증상: 같은 명령으로 처음에는 기동됐는데, 키를 새로 만들어 다시 띄우자 `blindIndexer` 빈 생성이 `Illegal base64 character 3a`로 실패
    - 원인: `openssl rand -base64`가 `/`로 시작하는 값을 만들면 Git Bash(MSYS)가 Windows 프로그램에 넘기는 환경 변수를 경로로 보고 `C:/Program Files/Git/...`로 바꾼다. 콜론(0x3a)이 들어가 Base64 디코딩이 실패한다 (`WHIK_X=/abc node -e ...`로 재현)
    - 해결: `MSYS2_ENV_CONV_EXCL=WHIK_`로 키 변수의 변환을 끄거나 PowerShell에서 실행한다. 코드 변경 없음
  - **예상과 다른 것** 새 시계열의 첫 묶음은 `rate()`에 잡히지 않는다
    - 재기동 직후 주변 조회를 30건 보내고 `histogram_quantile(0.99, ... rate(...[2m]))`를 조회하자 NaN이 나왔다. 30건을 더 보낸 뒤에야 값이 나왔고, `increase(...[3m])`는 약 36(외삽값)으로 두 번째 30건만 반영했다
    - 원인 (추정): Micrometer OTLP 지표는 누적(cumulative)값이라, 시계열의 첫 샘플이 이미 30이면 Prometheus는 이것을 증가분으로 보지 않는다
    - 측정 때 할 것: 측정 구간 전에 대상 API를 미리 호출(워밍업)해 시계열을 만들어 둔다
  - 남은 일·미확인: SQL 스팬 계측(필요할 때 후보 비교), 프로파일러(Pyroscope) 연결, Grafana 대시보드, `pg_stat_statements`. 스케줄러 스팬이 5초마다 트레이스로 쌓여 검색 결과를 덮는다 (필요하면 샘플링에서 제외 검토). `application_name`은 compose 서비스 연결이 JDBC URL에 넣어 준 것이라 다른 환경에서는 따로 설정해야 한다

- 2026-12-06 **EXP-02 실험 도구** (PG 호출과 DB 트랜잭션 → 커넥션 풀 고갈 재현 준비. 공식 측정·결론은 EXP-02 문서에서)
  - 만든 것
    - SQL 스팬 (서버 코드, 운영 관측): `datasource-micrometer-spring-boot` 2.3.1. 반납 트레이스에 `connection`(커넥션을 요청한 때부터 돌려줄 때까지, `acquired` 이벤트가 실제로 받은 시각), `query`, `result-set`, `generated-keys` 스팬이 HTTP 서버 스팬·Feign 스팬과 같은 트레이스에 남는다
    - 실험 앱: `apps/api/src/experiment`(별도 소스셋) + `experimentBootJar` → `infra/experiment/Dockerfile`(eclipse-temurin 25 JDK + Pyroscope 자바 에이전트 2.9.2) → compose 서비스 `api-exp`(profile `experiment`, CPU 2 / 메모리 2GB, 포트 8081, DB `whik_exp`)
    - 조건 A·B·C·D·B-OSIV를 기동 설정(`whik.experiment.variant`, `spring.jpa.open-in-view`)으로 고르고, 반납 입구는 `POST /experiments/rentals/{rentalId}/return` 하나. A·B·C에서는 운영 처리기(`RentalPaymentHandler`) 빈을 빈 정의 단계에서 지운다
    - 가짜 PG: `wiremock/wiremock:3.13.2` + 토스 모양 매핑(빌링키 발급, 빌링 승인, 취소, 주문 조회). 승인 지연은 실행 스크립트가 관리 API로 우선순위 높은 스텁을 올려 바꾼다 (기본 25초)
    - 부하: k6(`grafana/k6:1.8.3`) 시드(운영 API로 가입 → 면허 → 카드 → 기기 → 대여 → 잠금 해제 응답) → 워밍업(PG 지연 0) → 본 부하(주변 조회 20rps + 위치 보고 20rps, 30초에 반납 20건 동시)
    - 실행 스크립트 `experiments/exp02-pg-in-tx/run.sh <조건>`: DB 초기화, 앱 재기동, 시드, 워밍업, 본 부하, 1초 간격 `pg_stat_activity`·`pg_locks` 스냅숏, 반납 후 5·20·35초 스레드 덤프, 끝난 뒤 결제 상태, `meta.json`(커밋·파라미터·시각)
    - 대시보드 `EXP-02 커넥션 풀 고갈`(uid `exp02-pool`, 패널 17개)과 캡처 도구 `tools/capture/capture.mjs`(Playwright 1.65.2, 시간 구간·요소·좌표에 빨간 상자)
  - 결정과 이유
    - **SQL 스팬은 datasource-micrometer**: 앱의 다른 계측(HTTP, Feign)이 Micrometer Observation이라 같은 트레이스·같은 설정 체계로 묶인다. 커넥션 획득 대기 + 보유 시간을 `connection` 스팬 하나로 볼 수 있다 (이번 실험의 핵심). 2.x가 Spring Boot 4.x 라인이고(README 호환표, 2.3.1은 Boot 4.1.2로 빌드), 4.2.0에서 기동·스팬을 확인했다. OpenTelemetry JDBC 라이브러리 계측(`opentelemetry-jdbc` 2.34.0-alpha)은 비교하지 않았다 (사용자 승인 후보가 먼저 동작해서). 관측 도구 ADR에서 함께 정리한다
    - **바인드 값은 남기지 않는다**: `jdbc.datasource-proxy.include-parameter-values=false`(기본값, 명시). 가입·면허·카드 등록 트레이스를 열어 보니 속성은 `jdbc.query[0]`(`insert into identity_verifications (...) values (?,?,...)`처럼 자리표시자), `jdbc.row-count`, `jdbc.row-affected`, `jdbc.generated-keys`(ID)뿐이고 `jdbc.params`는 없다
    - **실험 코드는 test가 아니라 별도 소스셋**: test 실행 클래스패스에는 `config/application.yml`(테스트 키, PG 응답 대기 1초, OTLP 내보내기 끔, 배치 끔)과 JUnit·Testcontainers·WireMock이 같이 실린다. 실험 jar에 그대로 들어가면 실험 조건이 몰래 바뀐다. 별도 소스셋은 main 출력과 main 의존성만 물려받고, `./gradlew build`에는 들어가지 않는다 (실행 스크립트가 매번 빌드하므로 깨지면 그때 드러난다)
    - **CPU 2 / 메모리 2GB**: 작은 운영 인스턴스 한 대 가정. 메모리 1792MB 미만이면 JVM이 G1 대신 SerialGC를 고르므로 그 경계를 피하고, `-XX:+UseG1GC`로 고정했다. 힙은 `MaxRAMPercentage=75`
    - **실험 DB 분리(`whik_exp`)**: 조건마다 DB를 지우고 다시 만들어 시작 상태를 같게 한다. 개발 DB(`whik`)는 건드리지 않는다. postgres-exporter는 클러스터 전체 세션을 `datname`으로 나눠 주므로 대시보드는 `datname="whik_exp"`로 거른다
    - **시드는 운영 API로**: 카드 등록이 가짜 PG 빌링키 발급을 거치고, 대여는 잠금 해제 응답까지 흉내 낸다 (테스트의 `ApiTestSupport`와 같은 흐름). 개인정보는 `실험회원NN`, `0100000NNNN` 같은 누가 봐도 가짜인 값
    - **lgtm Prometheus에 `created-timestamp-zero-ingestion`**: OTLP 누적 지표의 시작 시각(StartTimeUnixNano)에 0 샘플을 넣는다. 스모크 실행에서 실행 중 처음 생긴 오류 시계열(위치 보고 500 3건, 주변 조회 500 1건)이 `increase()`로 3.0, 1.0으로 잡혀 k6 실패 수와 맞았다. 위의 "새 시계열 첫 묶음" 문제를 덮는다. 워밍업은 그대로 둔다
    - **서킷 브레이커는 운영 설정 그대로**: 25초 지연이면 느린 호출 비율로 열릴 수 있다. 실제 동작이므로 끄지 않고 대시보드(15·16번)와 `db-after.txt`로 보이게 했다. `CB=off`로 창을 1000건으로 늘려 비교할 수 있다
  - Pyroscope: 에이전트 2.9.2(async-profiler 4.5.0.0 내장)가 JDK 25.0.5.1에서 `Profiling started`, lgtm의 Pyroscope(4040)가 `whik-api-exp`의 `wall`·`process_cpu` 프로파일을 받는다 (라벨 `variant`, `osiv`, `run`). JDK 25가 네이티브 라이브러리 로드에 "restricted method" 경고를 내서 `--enable-native-access=ALL-UNNAMED`를 붙였다
  - **트러블슈팅** 첫 스모크 실행(A)에서 반납이 25초가 아니라 59ms에 끝남
    - 증상: 반납 20건 평균 59ms. 끝난 뒤 결제는 FAILED 12, UNKNOWN 3, READY 7, PG 요청 기록은 DECLINED 12(`NOT_FOUND_PAYMENT`), NOT_SENT 17, UNKNOWN 3
    - 원인: 가짜 PG 승인 응답 템플릿의 끝이 `{{jsonPath request.body '$.amount'}}}`였다. Handlebars가 `}}}`를 세 겹 괄호로 읽어 템플릿 오류 → WireMock이 500 → 앱은 결과 모름(UNKNOWN) → 대사 배치가 주문 조회(가짜 PG는 항상 404) → 거절로 정리, 실패가 쌓여 서킷이 열려 나머지는 NOT_SENT. 반납이 빨랐던 것은 PG가 바로 500을 돌려줬기 때문
    - 해결: JSON 끝 괄호 앞에 공백(`}} }`). curl로 승인 응답·25초 지연을 확인하고 다시 실행
    - 배운 것: 가짜 외부 시스템도 응답을 먼저 직접 확인한다. PG 장애(5xx) → UNKNOWN → 대사 → 서킷 열림 경로가 실제로 이어지는 것은 덤으로 확인했다
  - **트러블슈팅** 대시보드 JSON을 고쳐도 Grafana에 반영되지 않음
    - 증상: PG(Feign) 패널이 비어 있어 지표 라벨을 고쳤는데(`clientName`은 `toss-payments`가 아니라 `com.whik.infrastructure.payment.toss.TossPaymentsClient`), 컨테이너 안 파일은 바뀌었지만 Grafana 대시보드는 그대로(`updated` 시각 그대로)
    - 원인: 미확인. 프로비저닝 주기(`updateIntervalSeconds: 10`)로 다시 읽히지 않았다. 익명 사용자는 서버 관리자가 아니라 `/api/admin/provisioning/dashboards/reload`도 거부된다
    - 해결: `docker compose restart lgtm`(컨테이너를 다시 만들지 않아 지표·트레이스·프로파일은 남는다). 프로비저닝 파일 주석에 적었다
  - **예상과 다른 것** C 조건(@Async 없는 AFTER_COMMIT 리스너)은 결제를 하지 못한다 (스모크, 1회)
    - 반납은 평균 47ms에 200으로 끝났고 PG를 25초 기다리지 않았다. 끝난 뒤 결제는 1건(IN_PROGRESS)뿐이고 대여 22건이 ENDED로 남았다
    - 로그: `TransactionSynchronization.afterCompletion threw exception` + `WhikException: PAYMENT_NOT_FOUND`. 스택은 `TransactionalApplicationListenerSynchronization$PlatformSynchronization.afterCompletion` → 리스너 → `PaymentService.approve` → `prepareApproval`의 `findPayment`
    - 해석 (일부 추정): Spring 7에서 AFTER_COMMIT 리스너는 커밋이 끝난 뒤 afterCompletion 단계에서 돈다. 이때 `TransactionRunner`(REQUIRED)는 이미 끝난 트랜잭션에 "참여"해서 첫 구간에서 저장한 결제가 커밋되지 않고, 다음 구간에서 그 결제를 찾지 못한다. afterCompletion에서 난 예외는 로그만 남기고 삼켜져 반납 응답은 성공이다. 남은 결제 1건은 누락 결제 스캔(1분)이 만든 것으로 추정
    - 의미: Spring 문서의 경고("트랜잭션 자원이 아직 활성일 수 있다")가 커넥션 점유가 아니라 **결제 유실**로 나타났다. C를 "커넥션을 쥐는가"로 재려면 리스너 안에서 새 트랜잭션(REQUIRES_NEW)이 필요하다. 조건을 어떻게 바꿀지는 측정 전에 정한다
  - **예상과 다른 것** A 조건에서 대기 요청 수(pending)가 10~30이 아니라 199까지 오른다 (스모크)
    - 반납 10건이 커넥션 10개를 PG 응답(25초) 동안 쥐고, 나머지 반납 10건과 배경 요청이 모두 풀에서 기다린다. Tomcat 요청 스레드 200개가 다 차서(busy 200) pending은 199에서 멈춘다. 반납 후 20초 스레드 덤프에서 `http-nio-8080-exec` 200개 중 189개가 `HikariPool` → `ConcurrentBag.borrow`에서 TIMED_WAITING
    - k6가 본 배경 요청 최대 지연(약 43초)이 서버 지표(`http.server.requests` max 약 26~30초)보다 길다. 차이는 Tomcat 스레드가 모자라 연결이 스레드를 받기 전에 기다린 시간으로 보인다 (서버 지표에 안 잡힘, 미검증)
    - Hikari 획득 시간 초과(30초)는 A 스모크 3회에서 4건, 8건, 1건뿐이었다. 반납 1차 10건이 25초 뒤 커넥션을 돌려주면 기다리던 요청 대부분이 30초 전에 받는 것으로 보인다 (미검증)
    - 서킷 브레이커는 끝난 뒤 OPEN이었지만 A의 2차 반납 10건도 모두 승인됐다 (결제 22건 APPROVED). 1차 10건의 느린 호출이 기록되는 순간과 2차 호출이 서킷을 통과하는 순간이 거의 같아서로 보인다 (미검증)
  - **예상과 다른 것** 기본 히스토그램 상한(30초) 때문에 50초짜리 반납이 p99 30초로 보였다
    - 실험 설정(`application-exp.yml`)에서 `maximum-expected-value`를 `http.server.requests` 120초 등으로 올렸다. 다시 실행하자 반납 p99가 약 51초로 나왔다. 패널 6에는 max 선도 함께 그린다
  - 스모크 실행 관찰 (공식 측정 아님, 조건마다 1회, 커밋 93cf94f + 작업 중 변경)
    - A(150초): 반납 25.0~50.6초(평균 37.6초), 주변 조회 p90 23.7초·최대 44.1초, 위치 보고 최대 43.5초, 실패 주변 조회 2건·위치 보고 6건, k6 `dropped_iterations` 855, Hikari pending 최대 199, `idle in transaction` 10개(마지막 쿼리 `insert into pg_transactions`, 1초 스냅숏)
    - D(100초): 반납 27~55ms, 주변 조회 최대 136ms, 위치 보고 최대 301ms, 실패 0, pending 0. 서킷이 열려 PG 요청 기록 NOT_SENT 8, 결제 READY 4로 남음
    - 트레이스(A): 반납 하나가 50.07초. `connection` 스팬 0~50.07초, 첫 `query`는 25.0초(커넥션을 25초 기다림), Feign `HTTP POST /v1/billing/{billingKey}` 25.0초가 `connection` 안에 있고, `update rentals/devices/payments`는 PG 응답 뒤 커밋 직전에 나간다
  - 남은 일·미확인: B·B-OSIV 조건은 아직 돌리지 않았다. k6 `dropped_iterations`(A에서 약 850)는 부하 생성기가 VU를 제때 못 만들어 보낸 부하가 준 것이라, 조건 비교 전에 `PRE_VUS`를 정해야 한다. 스레드 덤프 시각은 k6 컨테이너 기동만큼(약 1초) 어긋난다

- 2026-12-06 **EXP-02 공식 측정 준비** (조건 C-NS 추가, 부하 생성기·스레드 덤프 보정)
  - **C 조건의 원인 확인** (Spring Framework 7.1.0, Hibernate 7.4.15 소스)
    - `@TransactionalEventListener(AFTER_COMMIT)`는 `TransactionalApplicationListenerSynchronization.PlatformSynchronization.afterCompletion(STATUS_COMMITTED)`에서 돈다. `AbstractPlatformTransactionManager.processCommit`의 순서는 `doCommit` → `triggerAfterCommit` → `triggerAfterCompletion`(여기서 리스너) → `cleanupAfterCompletion`(여기서 EntityManager·커넥션을 스레드에서 떼고 반납). 리스너가 도는 동안 `EntityManagerHolder`가 스레드에 묶여 있고 `isTransactionActive()`도 아직 true다
    - 그래서 결제 서비스의 `TransactionTemplate`(REQUIRED)은 "진행 중인 트랜잭션"으로 보고 합류한다 (`JpaTransactionObject.hasTransaction()`). 새 트랜잭션이 아니므로 구간 끝에서 커밋하지 않는다
    - Hibernate는 트랜잭션이 진행 중이 아니면(`!source.isTransactionInProgress()`) IDENTITY 키 엔티티의 INSERT를 미룬다 (`AbstractSaveEventListener`). 결제 엔티티의 id는 기본값 0인 채로 돌아오고, 다음 구간의 `findById(0)`이 비어 `PAYMENT_NOT_FOUND`가 난다. 미뤄진 INSERT는 끝내 실행되지 않는다 (공식 측정에서 트레이스로 확인할 것)
    - afterCompletion에서 난 예외는 `TransactionSynchronizationUtils`가 로그만 남기고 삼킨다 (`TransactionSynchronization.afterCompletion` 문서: "logged but not propagated"). 반납 응답은 200
  - **조건 C-NS 추가**: 리스너가 결제 호출을 `TransactionTemplate(PROPAGATION_NOT_SUPPORTED)`로 감싼다. 끝난 반납 트랜잭션을 보류(suspend: 스레드에서 EntityManager·커넥션 홀더를 떼어 둠)하고, 결제 서비스의 구간이 각자 새 트랜잭션을 연다
    - Spring 문서(`TransactionSynchronization.afterCommit`)는 여기서 `PROPAGATION_REQUIRES_NEW`를 권한다. 하지만 결제 호출 전체를 REQUIRES_NEW로 감싸면 PG 호출이 새 트랜잭션 안에 들어가 A와 같아진다. 구간 트랜잭션을 살리려고 NOT_SUPPORTED를 골랐다
    - 보류는 커넥션을 풀에 돌려주지 않는다 (홀더를 떼어 둘 뿐, 반납은 바깥 트랜잭션의 정리 단계에서). 그래서 반납 한 건이 커넥션을 두 개 쓰게 된다는 것이 재려는 점이다
  - **예상과 다른 것** C-NS 시험 실행(1회, 공식 아님)에서 커넥션 풀이 교착 상태가 됐다
    - 반납 후 5초 스레드 덤프: 요청 스레드 200개 중 184개가 `ConcurrentBag.borrow`, 그중 10개는 스택에 `SuspendingAfterCommitPaymentListener`가 있다. 반납 10건이 보류된 커넥션 10개를 쥔 채 결제 구간용 두 번째 커넥션을 기다리고, 풀에는 줄 커넥션이 없다. 아무도 진행하지 못하다가 30초 획득 시간 초과(이 실행에서 33건)로 풀린다
    - 반납 20건 모두 약 30초, 그중 10건은 실패 응답. 끝난 뒤 대여 ACTIVE 10, ENDED 8, PAID 4, 결제 APPROVED 4·IN_PROGRESS 1
    - PostgreSQL 쪽에서는 보류된 커넥션이 `idle`로 보인다 (커밋이 끝났으므로). `idle in transaction`은 최대 5개, 가장 긴 트랜잭션 0.07초. **DB만 보면 아무 이상이 없고 Hikari 지표와 스레드 덤프로만 보인다**
  - **트러블슈팅** k6 `dropped_iterations`
    - 증상: 스모크 A에서 약 850. 응답이 수십 초 막히면 일정 도착률을 지키려고 VU가 더 필요한데, `preAllocatedVUs` 50에서 도중에 VU를 만들며 못 따라갔다 (보낸 부하가 조건마다 달라진다)
    - 해결: `PRE_VUS` 기본값 1000. A 시험 실행에서 `dropped_iterations` 0, VU 최대 1,811(시나리오 2개 합), k6 컨테이너 메모리 최대 약 536MiB, CPU는 시작 순간(VU 2,000개 생성) 145% 뒤로 10% 아래. 부하 생성기가 병목이 아니다. 실행마다 `docker-stats.csv`로 남긴다
  - **트러블슈팅** 스레드 덤프가 늦게 찍힘 (관리 엔드포인트도 같이 막힌다)
    - 증상: A 시험 실행에서 반납 후 +20초 덤프가 51.8초, +35초 덤프가 53.0초에 찍혔다
    - 원인: `/actuator/threaddump`도 같은 Tomcat 커넥터의 요청 스레드에서 돈다. 요청 스레드 200개가 커넥션을 기다리며 다 막히면 덤프 요청도 Tomcat 작업 큐에서 기다린다. 장애 때 진단용 엔드포인트도 함께 못 쓴다는 뜻이다 (운영이면 관리 포트 분리 `management.server.port`를 검토할 근거)
    - 해결: `docker exec <api-exp> jcmd 1 Thread.print -l`로 바꿨다 (JVM에 직접 붙음, 요청·완료 시각을 `run.log`에 남김). C-NS 시험 실행에서 요청→완료 0.6~0.8초
  - Boot 4.2 Tomcat 기본값 (`spring-boot-tomcat` 4.2.0 `TomcatServerProperties`): `max-connections` 8192, `accept-count` 100, `threads.max` 200, `threads.max-queue-capacity` `Integer.MAX_VALUE`. A 시험 실행에서 `tomcat_connections_current` 최대 2,022 (요청 스레드 200개의 10배). 스레드를 못 받은 연결은 거부되지 않고 작업 큐에서 기다린다
  - **예상과 다른 것** lgtm 이미지의 기본 JVM 대시보드(`JVM Overview (OpenTelemetry)`)가 비어 있다
    - 패널 질의(Grafana API로 확인)가 OpenTelemetry 시맨틱 규약 이름·라벨을 기대한다: `http_server_request_duration_seconds_*`, `jvm_cpu_recent_utilization`, `jvm_memory_used{jvm_memory_type="heap"}`, 그리고 모두 `sum by (instance)`·`instance=~"$instance"`. 앱은 Micrometer 이름(`http_server_requests_milliseconds_*`, `jvm_memory_used_bytes{area, id}`)을 OTLP로 내보내고, 시계열에 `instance` 라벨이 없다 (`job`, `service_name`만). 이름이 겹치는 `jvm_threads_live`도 Instance 변수가 비어 그려지지 않는 것으로 보인다 (추정)
    - JVM 지표는 EXP-02 대시보드 13·14번 패널(우리 이름 기준)과 Explore에서 본다. OTel 자바 에이전트로 바꾸면 기본 대시보드가 채워질 것으로 보이지만 비교하지 않았다

- 2026-12-06 **EXP-02 공식 측정** (조건 6개 × 3회 + 보충 2회, 커밋 `a381b73`, 결과·해석은 [EXP-02](experiments/EXP-02-pg-call-in-transaction.md), 운영자 시점 추적은 [DIAG-01](diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md))
  - 한 줄 결과 (3회 중앙값): 주변 조회 p99 A 43.8초 / B 9.6ms / C 7.9ms / C-NS 28.8초 / D 8.3ms / B-OSIV 44.3초. Hikari pending A·C-NS·B-OSIV 약 200, B·C·D 0. 20회 모두 k6 `dropped_iterations` 0
  - **예상과 다른 것** C-NS는 3회 모두 커넥션 풀 교착 (시험 실행과 같음): 반납 10건이 실패 응답(500), 대여 10건이 진행 중으로 남음. PostgreSQL에서는 `idle`이라 `idle in transaction` 알림으로는 못 잡는다
  - **예상과 다른 것** B-OSIV의 획득 시간 초과가 A보다 훨씬 많다 (3회 모두 189 vs A 7~9). 트레이스에서 2차 반납이 커넥션을 받는 시각이 A는 25.04초·25.5초로 나뉘고 B-OSIV는 25.10~25.12초에 몰린다. 나뉘는 이유는 확인하지 못했다 (HikariCP 핸드오프 순서로 추정)
  - **예상과 다른 것** PG 지연 35초(Feign 30초 초과) 보충 실행: 1차 반납은 30초 뒤 결과 모름으로 200, 2차 반납 10건은 커넥션 획득 대기 30초를 넘겨 **반납 자체가 500**. 결과 모름 결제는 대사 배치가 가짜 PG 주문 조회(항상 404)를 보고 FAILED로 정리했다 (실제 PG와 다른 부분)
  - **예상과 다른 것** 서킷 브레이커는 고갈을 막지 못했다. A·B-OSIV는 반납 후 52초, B는 27초에 열렸는데 그때는 PG 호출이 이미 다 나갔다. `CB=off`로 돌린 A도 같은 결과
  - **예상과 다른 것** D에서 결제의 SQL·Feign 스팬이 반납 트레이스에 붙지 않고 부모 없는 트레이스로 남는다 (`@Async` 실행기에 관측 컨텍스트 전파 없음). 결제는 실행기 스레드 8개로 8건씩 25초 간격, 서킷이 열린 뒤 2~4건은 `NOT_SENT`
  - k6 max(45.5초)와 서버 max(30.0초)의 차이: A 2회차에서 691건이 서버 최대보다 오래 걸렸고 모두 Tomcat busy 200인 동안 시작했다 → Tomcat 작업 큐 대기로 본다 (추정, 큐 길이 지표가 없어 직접 재지 못함). `tomcat_connections_current`(약 2,021)는 k6 VU의 keep-alive 연결 수라 근거가 아니었다
  - **트러블슈팅** 실행 기록의 커밋이 코드 커밋과 다름: 실험 코드 커밋(`f4d20cb`) 뒤 문서 커밋(`a381b73`)을 하고 측정을 시작해 `meta.json`에 `a381b73`이 남았다. 코드는 같다. 측정 중에는 커밋하지 않았다 (`run.sh`는 HEAD와 `apps infra experiments`의 미커밋 변경만 본다)
  - **트러블슈팅** Tempo 검색 API가 앞자리 0을 뺀 트레이스 ID(30·31자)를 돌려줘 트레이스 조회가 실패했다. 32자로 앞을 0으로 채운다 (`capture-run.mjs`)
  - 캡처: 대시보드 패널·개요, Tempo 트레이스(스팬 시간 구간에 상자), Tempo 검색, Pyroscope wall, Loki를 조건별 2회차 실행에서 같은 크기·같은 상대 시간 범위로 찍었다. 캡처 도구에 `--json` 변수, 여러 그래프 시간 상자, 스팬 시간 상자, 요소 묶음 상자, 찍기 전 조작(검색어 입력·클릭), Loki·Prometheus Explore, 실패한 캡처 건너뛰기를 더했다
  - 확인한 것: C의 끝난 뒤 결제 3건(APPROVED 2, IN_PROGRESS 1)은 모두 누락 결제 스캔이 만들었다 (스캔 트레이스에서 PG 호출 25초 × 3번이 차례로). 워밍업 반납 2건도 반납 경로로는 결제되지 않았다. 스모크 때 "누락 결제 스캔이 만든 것으로 추정"을 트레이스로 확인한 것
  - 트레이스 확인: C 반납 트레이스의 SQL 스팬에 `insert into payments`가 없고 `select ... from payments` 두 번(대여 ID로, ID로)만 있다 → Hibernate가 트랜잭션이 진행 중이 아니어서 IDENTITY INSERT를 미뤘다는 해석과 맞는다

- 2026-12-06 **메모리·객체 관측** (풀 고갈 중 힙에 무엇이 쌓이나, 오픈소스로 "실시간 객체"를 볼 수 있나. 결과·도구 비교는 [DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md))
  - 배경: "Datadog·WhaTap은 어떤 객체가 쌓이는지 실시간으로 보여 주는데 우리 스택으로도 되나?" 리드 결정(사용자 승인): ① Pyroscope 할당·live 프로파일 ② Glowroot(opt-in) ③ 힙 덤프 + Eclipse MAT headless ④ `jcmd GC.class_histogram` 시계열 ⑤ JFR
  - 만든 것: 실행 스크립트 opt-in 스위치 `EXP_ALLOC`, `EXP_GLOWROOT`, `EXP_HISTO`, `EXP_HEAPDUMP_AT`, `EXP_JFR` (기본은 모두 꺼서 공식 조건 그대로, compose에는 빈 값). 실험 이미지에 Glowroot 0.14.8(체크섬 고정, 붙이는 것은 `JDK_JAVA_OPTIONS`로만). 분석 스크립트 `histo-diff.mjs`, `mat.sh`(MAT 1.17.0, SHA-512 고정), `pyro-alloc.mjs`, `memory-metrics.mjs`, `capture-glowroot.sh`. 캡처 도구가 Grafana 밖 주소(`http://localhost:4000`, `file://`)도 찍게 했다
  - 결정과 이유
    - **히스토그램은 `-all` 없이** (살아 있는 객체만, Full GC를 요청): 질문이 "무엇이 붙잡혀 쌓이나"라서 수거 전 쓰레기까지 세는 `-all`은 Young 쓰레기에 묻힌다. 대신 Full GC 139~164ms가 측정에 섞이므로 공식 실행과 분리했다
    - **실행을 도구별로 나눔**: alloc(A·D), 히스토그램 + JFR(A), 히스토그램(D), 덤프 + 히스토그램(A), Glowroot(A 2회, D 1회). 한 실행에 다 켜면 무엇이 결과를 흔들었는지 가를 수 없다
    - **MAT는 리눅스 컨테이너에서 equinox 런처 jar를 java로 직접**: `ParseHeapDump.sh`는 네이티브 런처를 부르는데 컨테이너에 GTK가 없다. 런처 jar로 돌리면 GUI 의존이 없다 (네이티브 런처가 실제로 실패하는지는 시도하지 않았다)
  - **예상과 다른 것** 힙 덤프의 1위(살아 있는 힙의 26.6%, 34.3MB)가 **k6 연결 1,996개의 소켓 버퍼**였다. D에서도 같은 수만큼 열리고 부하가 끝나면 0이 된다. D와 비교하지 않았으면 "Tomcat 소켓 누수"로 잘못 읽을 뻔했다
  - **예상과 다른 것** Old Gen 그래프는 장애 뒤에도 안 내려오지만(공식 A 3회 회복 뒤 159~162MB) Full GC 뒤 살아 있는 힙은 부하 종료 20초 뒤 114.2MB로 반납 전(113.8MB)과 같았다. G1이 혼합 GC 전까지 죽은 Old를 그대로 두는 것으로 본다 (추정, GC 로그로 확인 안 함)
  - **예상과 다른 것** Pyroscope 할당 프로파일의 맨 끝 프레임은 **할당한 메서드**(`java/lang/reflect/Method.copy`)이고 할당된 클래스가 아니다. async-profiler는 클래스를 기록하지만 Grafana `jfr-parser`가 스택만 쓴다 (소스 확인). 같은 시간 JFR `allocation-by-class`는 클래스를 보여 준다. live 프로파일 1위는 Pyroscope 에이전트 자신의 업로드 버퍼(`okio/Segment`)였고, 구간별 표본 수가 225~86,805로 흔들렸다 (원인 미확인)
  - **예상과 다른 것** 관측 도구가 결과를 흔든다 (각 1회): 히스토그램 5번 + JFR을 켠 A는 획득 시간 초과가 0(공식 7~9), 주변 조회 p99 39.4초(43.8초). 히스토그램을 켠 D는 주변 조회 p99 102.7ms(8.3ms). alloc을 켠 D는 반납 p50 57ms(23ms), Glowroot를 붙인 D는 39ms
  - **예상과 다른 것** Glowroot UI는 요청 스레드 200개가 모두 막힌 순간에도 응답했다 (Tomcat이 아닌 자체 Netty 서버). actuator 스레드 덤프가 늦게 찍힌 것(앞 로그)과 대조된다
  - **예상과 다른 것** Glowroot 기본값이 개인정보·결제 자격 증명을 기록한다: JDBC 바인드 값(`.*`), 요청 파라미터(`*`)는 설정으로 껐지만, 트레이스 상세의 `Request query string`(주변 조회 위경도)과 HTTP 클라이언트 항목의 전체 URL(`/v1/billing/<빌링키>`)은 남는다. 끄는 플러그인 속성을 찾지 못했다
  - **사실 확인 (리드 전제 수정)**: Glowroot의 JDK 25 지원은 0.14.8에서 처음이 아니다 (0.14.5 "better support for jdk25", 0.14.8-beta.3 JEP 512). MAT 1.17.0은 Java 17이 아니라 **Java 21 이상**이 필요하다 (다운로드 페이지). Elastic APM 자바 에이전트는 1.57.1부터 Spring Boot 4.x·Spring MVC 7.x를 지원한다고 문서에 있다 ("Boot 4 미지원"은 지금은 틀림, 직접 붙여 보지는 않음)
  - **트러블슈팅** 캡처 도구가 Glowroot·MAT 화면을 못 찍음
    - 증상: `url`에 `http://localhost:4000/...`을 주면 Grafana 주소 뒤에 붙어 엉뚱한 주소가 된다
    - 원인: `capture.mjs`가 모든 `url`을 Grafana 기준 상대 경로로 다뤘다
    - 해결: `http`·`https`·`file`로 시작하면 그대로 쓰게 했다
  - **트러블슈팅** Glowroot 히스토그램 캡처가 30초 기다리다 실패
    - 증상: `td:has-text("byte[]")`를 기다리다 시간 초과
    - 원인: Glowroot 표는 클래스 이름 칸이 `td`가 아니라 `th scope="row"`다 (정렬 기준에 따라 막대 그래프가 그 안에 들어간다)
    - 해결: `tr:has(:text-is("..."))`로 행을 잡고, 개수 정렬은 머리글 클릭 대신 URL 파라미터(`sort-attribute=count`)로
  - **트러블슈팅** Glowroot 캡처의 상자 설명이 잘림 → 1회차 실행을 버리고 다시 실행
    - 증상: 히스토그램 표 오른쪽에 붙인 설명이 캡처 영역(`.gt-main-column`) 밖으로 나가 잘렸다
    - 원인: 장애 중 화면은 그 순간에만 찍을 수 있어 고쳐 찍을 수 없다
    - 해결: 설명을 상자 위로 옮기고 같은 조건으로 한 번 더 실행했다 (캡처는 2회차 `20261206-173621-A-glowroot`)
  - 남은 일·미확인: 스레드 스택(힙 밖)은 NMT를 켜야 보인다 (M6). JFR `path-to-gc-roots=true`인데 루트가 `N/A`인 이유. Tomcat 작업 큐 길이를 지표로 내보내는 방법(지금은 히스토그램으로만 봤다). Datadog Live Heap이 표본을 세션을 넘어 추적하는지. Eclipse Jifa는 시도하지 않았다 (마지막 릴리스 0.2.0, 2023-10)

- 2026-12-06 **Phase 3 블로그 2편 velog 게시**
  - [OTel·LGTM 관측 기반](https://velog.io/@dygks684/otel-lgtm-jvm-observability) (`blog/phase03-01-otel-lgtm-observability.md`), [트랜잭션 안 PG 호출과 커넥션 풀 고갈](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool) (`blog/phase03-02-pg-call-in-transaction.md`). 두 글이 서로를 링크한다
  - 게시본은 저장소 상대 링크를 GitHub 링크로, 이미지를 raw 이미지 주소로 바꿨다. 짤은 velog에 직접 올렸다 (짤 파일은 저작권 때문에 저장소에 없다)
  - 2026-12-06 수정본 반영: 작성자가 게시본을 검토하고 프로젝트 맥락(Phase·사이드 프로젝트 언급), Pinpoint, 설정·트러블슈팅 과정 서술, 비유 표현을 빼 달라고 요청했다. 두 글을 그 방향으로 다시 쓰고 velog에는 작성자 검토 전까지 비공개로 두었다. 저장소 초안은 velog 수정본과 같게 맞췄다 (링크는 절대 주소)
  - 2026-12-06 3차 수정: 작성자가 번역투("영어를 번역한 느낌")를 없애고 핵심만 남기며, 주제와 무관한 설정·설정 오류 이야기를 빼 달라고 요청했다. 소제목은 작성자 형식으로 통일했다 (H2 "키워드 — 질문", H3 "주제 — 짧은 설명"). 분량은 1편 약 18,000자, 2편 약 20,000자. velog에는 작성자 검토 전까지 비공개로 두었고, 저장소 초안은 3차 수정본과 같게 맞췄다
  - 2026-12-06 검수: 검수 스킬(`kr-tech-blog-review`, 국내 테크블로그 14편 + 작성자 글·피드백 분석)로 1·2편을 검수했다. 사실을 정정했고(계산값 8.3분, 1차/2차 반납 정의, 서킷 최소 호출 수 조건, connection 스팬 정의 = 획득 요청부터 반환까지), velog는 비공개 상태를 유지했다
  - 2026-12-06 3편 "내가 기억하기 위한 otel-lgtm"(Grafana에서 지표·트레이스·로그·프로파일을 어디서 무엇을 눌러 보는지 단계별 안내, 캡처 21장, 수치 근거는 EXP-02 부록) 작성·검수 후 velog 비공개 게시(https://velog.io/@dygks684/otel-lgtm-how-to)
  - 2026-12-06 2편 제목을 도메인 대신 기술 관점으로 변경하고("트랜잭션 안의 외부 API 호출은 커넥션 풀을 어떻게 고갈시킬까 (feat. HikariCP)") 도입에 가정한 서비스 설명 추가(작성자 요청), 3편 제목은 작성자가 "내가 기억하기 위한 otel-lgtm"으로 변경. 저장소 초안을 velog 현재본과 같게 맞췄다
