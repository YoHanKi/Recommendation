# ADR-0003: PG 연동 — 토스페이먼츠 + 이지페이(KICC) 테스트 환경, OpenFeign + Resilience4j

- 상태: 채택 (딥다이브 TBD)
- 날짜: 2026-12-04
- 관련: [기능 MVP 설계 3.3 결제](../03-mvp-design.md#33-결제), [코드 가이드 1.4](../CODE_GUIDE.md#14-개인정보와-결제정보)

## 배경

결제를 실무 수준으로 다루기로 했다 (빌링키, 멱등 결제, 응답 없음 대사, 취소). 가짜 PG만으로는 실제 PG가 돌려주는 오류 형태, 타임아웃, 멱등 처리 방식을 겪을 수 없다.

판단 기준:

1. 실제 PG API의 동작(인증, 멱등성, 오류 응답, 타임아웃)을 직접 겪을 수 있는가
2. PG 포트(`PaymentGateway`)가 특정 PG에 치우치지 않았는지 검증되는가
3. 돈이 움직이지 않는가 (테스트 환경)

## 후보

| 후보 | 기준 1 | 기준 2 | 기준 3 |
|---|---|---|---|
| 가짜 PG만 | × | × 구현 하나 | ○ |
| 토스페이먼츠 테스트 환경 하나 | ○ | △ 구현 하나라 포트가 토스 모양이 되기 쉽다 | ○ |
| **토스페이먼츠 + 이지페이 테스트 환경** | ○ | ○ 방식이 다른 두 PG가 같은 포트를 구현 | ○ |
| PG 통합 서비스(PortOne 등) 경유 | △ PG 차이가 감춰진다 | × | ○ |

## 결정

**토스페이먼츠와 이지페이(KICC) 두 테스트 환경과 연동한다** (사용자 선택). HTTP 클라이언트는 **Spring Cloud OpenFeign**, 장애 차단은 **Resilience4j 서킷 브레이커**를 쓴다 (사용자 선택).

두 PG는 같은 일을 다르게 한다. 이 차이가 포트 설계를 검증한다.

| | 토스페이먼츠 | 이지페이 (KICC) |
|---|---|---|
| 인증 | `Authorization: Basic base64(시크릿키:)` | 요청·응답 본문의 `msgAuthValue` = HMAC-SHA256 |
| 멱등 키 | `Idempotency-Key` 헤더, 15일 유효 | 본문 `shopTransactionId`, 당일 자정까지 유효, 재사용 시 중복 오류 |
| 업무 실패 | HTTP 4xx + `{code, message}` | HTTP 200 + `resCd` ≠ `0000` |
| 결제에 필요한 것 | 빌링키 + `customerKey` | 빌링키(batchKey)만 |
| 응답 없음 대사 | `orderId`로 결제 조회 | `shopTransactionId` + 요청 날짜로 조회 (어제·오늘만) |

### 구현 요약

- `PgCallGuard`가 모든 PG 호출을 PG별 서킷 브레이커(`toss-payments`, `easypay`)로 감싸고, 결과를 네 가지로 나눈다.
  - `Success`
  - `Declined`: PG가 거절했고 결과가 확정됐다
  - `Unknown`: 요청이 도착했을 수 있다 (응답 시간 초과, 5xx, 응답 위변조 의심) → 다시 보내지 않고 조회한다
  - `NotSent`: 보내지 않았다 (서킷 열림, 연결 실패) → 다시 보내도 안전하다
- 카드 거절(`PgDeclinedException`)은 서킷 실패로 세지 않는다 (`ignore-exceptions`). PG는 정상이기 때문이다.
- Feign 재시도는 쓰지 않는다 (Spring Cloud OpenFeign 기본값 `Retryer.NEVER_RETRY`). 결제 POST를 자동 재시도하면 이중 결제 위험이 있다.
- Spring Cloud CircuitBreaker 추상화(`spring-cloud-starter-circuitbreaker-resilience4j`)는 쓰지 않고 `resilience4j-spring-boot4`를 직접 쓴다. 추상화는 기본으로 1초 TimeLimiter와 별도 스레드 실행을 끼워 넣는다. 그러면 PG 응답 대기(30초)보다 먼저 끊고, 설정 효과를 측정하기 어렵다. Feign에 서킷 브레이커를 자동으로 붙이는 통합 기능도 그래서 쓰지 않았다.
- 키는 저장소에 두지 않는다: `WHIK_PG_TOSS_SECRET_KEY`, `WHIK_PG_EASYPAY_MALL_ID`, `WHIK_PG_EASYPAY_SECRET_KEY`.

## 결과와 감수한 점

- **비용**: 연동이 둘이다. 빌링키가 발급한 PG에 묶이므로, 한 PG가 장애일 때 그 PG로 등록된 카드는 다른 PG로 돌려 결제할 수 없다 (이중화가 아니라 분산).
- **확인하지 못한 것**:
  - 이지페이 테스트 MID가 정기결제(빌키)를 지원하는지 (KICC 문서에 없음)
  - 이지페이 빌링키 발급 응답의 `msgAuthValue` 평문 구성 (문서 예시에 amount가 없음)
  - 토스 테스트 키로 자동결제 API가 바로 되는지 (문서상 자동결제는 계약된 MID 필요 언급)
  - 실제 테스트 환경 호출로 확인한다.
- **OpenFeign 상태**: Spring Cloud OpenFeign은 기능 추가를 멈추고 유지보수만 하는 상태로 알려져 있고, Spring은 HTTP Interface 클라이언트(`@HttpExchange`)를 권장한다. 이 프로젝트는 사용자 선택으로 OpenFeign을 쓴다. 바꿀 때는 `infrastructure.payment`의 클라이언트만 바뀐다.
- **재검토 조건**: 서킷 브레이커 설정 실측(EXP)에서 Feign 기본 HTTP 클라이언트(HttpURLConnection)의 커넥션 관리가 문제가 되면 HTTP 클라이언트 구현 교체를 비교한다.

## 딥다이브

> 2026-12-05 (사용자 결정): Phase 3에서 관련 측정·작업을 할 때 함께 쓴다. 그때까지 이 ADR은 닫지 않는다.

TBD. DIVE 없이 이 ADR을 닫지 않는다. 후보:

- 결제의 "실패" 세 종류(거절 / 결과 모름 / 안 보냄)와 PG별 멱등 키 모델, 망취소·대사
- Resilience4j 서킷 브레이커 상태 전이와 슬라이딩 윈도, 느린 호출 판정, Feign 타임아웃과의 관계 (설정 실측 EXP와 함께)
- HMAC 메시지 인증과 상수 시간 비교

## 참고

- 토스페이먼츠 개발자센터: [API 키](https://docs.tosspayments.com/reference/using-api/api-keys), [인증·멱등키 헤더](https://docs.tosspayments.com/reference/using-api/authorization), [자동결제 API 연동](https://docs.tosspayments.com/guides/v2/billing/integration-api), [에러 코드](https://docs.tosspayments.com/reference/error-codes)
- KICC 개발자 문서: [정기결제 빌키 발급](https://docs.kicc.co.kr/en/docs/online-payment/billing/issue-key), [빌키 결제](https://docs.kicc.co.kr/en/docs/online-payment/billing/payment), [취소](https://docs.kicc.co.kr/en/docs/online-payment/management/cancel), [멱등성](https://docs.kicc.co.kr/en/docs/online-payment/common/idempotency), [메시지 인증](https://docs.kicc.co.kr/en/docs/support/glossary/message-authentication), [테스트 MID 발급](https://docs.kicc.co.kr/en/docs/sandbox/issuance-id)
