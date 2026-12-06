# DIAG-01. 반납이 몰린 순간 주변 조회가 45초 걸린다 (PG 호출이 트랜잭션 안에서 커넥션 풀을 고갈)

- Phase: 3 (관련 문제: P13 과부하 보호와 장애 격리, 결제 ADR-0005)
- 날짜: 2026-12-06
- 관련: [EXP-02](../experiments/EXP-02-pg-call-in-transaction.md), [ADR-0003](../adr/0003-pg-integration.md), [ADR-0005](../adr/0005-payment-reliability.md)
- 상태: 원인 확인 (재현 실험의 조건 A)

> 진단은 "무엇이 이상한지 알아챈 순간부터 원인을 확인할 때까지"의 기록이다. 이 문서는 EXP-02 조건 A를 일부러 재현한 실행 하나(`20261206-155915-A`)를, 원인을 모르는 운영자가 도구로 쫓아가는 순서로 다시 걸어 본 것이다. 가이드: [모니터링·진단 가이드](../04-observability-guide.md) 4·5·8장.

## 1. 증상

- 이용자가 겪는 것: 지도 첫 화면(주변 기기 조회)이 수십 초 동안 뜨지 않는다. 같은 시간에 기기 위치 보고도 수십 초씩 걸리고 일부는 500으로 실패한다. 반납 버튼은 25~50초 뒤에 응답한다
- 지표(k6가 본 것, 본 부하 150초 전체): 주변 조회 p50 3.5ms인데 p99 44.3초, 최대 45.5초, 1초 넘은 요청 1,075건 / 3,000건, 실패 6건(500). 위치 보고 p99 44.1초, 최대 45.4초, 실패 3건
- 조건: 반납 20건이 한꺼번에 들어온 순간(16:00:18)부터 약 50초. 가짜 PG 승인 지연 25초, 주변 조회·위치 보고 각 20rps, Hikari 풀 10개, Tomcat 요청 스레드 200개. 커밋 `a381b73`

## 2. 첫 신호

대시보드 `EXP-02 커넥션 풀 고갈`(가이드 4.1 RED, 4.2 USE)에서 먼저 본 순서.

| 지표 (패널) | 평소 (반납 전 30초) | 이상 시점 (반납 후) | 기준값 (가이드 7장 초안) |
|---|---|---|---|
| uri별 응답 시간 max (6) | 수 ms | 주변 조회·위치 보고 30.0초, 반납 50.6초 (서버 지표) | 주변 조회 p99 > 100ms 5분 |
| Hikari pending (1) | 0 | 199 (반납 후 1초부터 56초까지) | pending > 0이 1분 |
| Hikari active (1) | 0~1 | 10 / 10 | - |
| Tomcat busy (5) | 0 (1초 샘플) | 200 / 200 (반납 후 1~55초) | - |
| 커넥션 획득 시간 max (3) | 0.4ms | 30.0초 (= 획득 대기 상한) | - |
| 획득 시간 초과 누적 (2) | 0 | 9 | 1건 이상이면 확인 |

**한 API만이 아니라 반납과 상관없는 API까지 같은 순간에 함께 느려졌다**는 것이 첫 단서다. 특정 쿼리가 아니라 공유 자원(요청 스레드, 커넥션 풀, 실행기) 문제를 먼저 의심한다 (가이드 P13).

## 3. 가설과 확인

| # | 가설 | 확인 방법 (도구·쿼리) | 결과 | 캡처·근거 |
|---|---|---|---|---|
| 1 | 주변 조회 쿼리 자체가 느려졌다 (락, 실행 계획) | 느린 주변 조회 트레이스 하나를 연다 (Tempo `{name="http get /api/v1/devices/nearby" && duration > 20s}`) | **아님**. 26.3초짜리 요청에서 `connection` 스팬의 `acquired` 이벤트가 26.3초, `query` 스팬은 1ms 미만. 시간은 전부 커넥션을 받기 전에 썼다. 락 패널(12)도 평소와 같다 | `20261206-P13-tempo-exp02-nearby-trace-A.png` |
| 2 | 앱 CPU·GC 포화 | docker stats(`docker-stats.csv`), JVM 스레드 상태(13), 힙(14) | **아님**. 반납 후 5~46초 앱 CPU 5~35%(2코어 = 200% 기준). JVM 스레드 TIMED_WAITING 30 → 최대 230, RUNNABLE 8 → 최대 24 (그중 10개는 소켓 읽기 중인 PG 호출). CPU는 막혔던 요청이 한꺼번에 풀린 49~52초에만 121~207% | `20261206-P13-grafana-exp02-jvm-threads-A.png` |
| 3 | 커넥션 풀 고갈 | Hikari 패널(1·2·3), 스레드 덤프(+5·+20·+35초) | **맞음**. active 10/10, pending 199, 획득 대기 최대 30초, 시간 초과 9건. 스레드 덤프 +20초: 요청 스레드 200개 중 190개가 `HikariPool.getConnection` → `ConcurrentBag.borrow`(TIMED_WAITING) | `20261206-P13-grafana-exp02-hikari-A.png`, [텍스트](../../experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt) |
| 4 | 커넥션을 쥔 쪽은 오래 걸리는 쿼리다 | `pg_stat_activity` (패널 10·11, 1초 스냅숏) | **아님 → 더 나쁜 것**. 10개 세션 모두 `idle in transaction`, 마지막 쿼리 `insert into pg_transactions ...`, 트랜잭션 나이 최대 25.0초. DB는 일을 하지 않고 앱이 트랜잭션을 연 채 무언가를 기다린다 | `20261206-P13-grafana-exp02-pg-activity-A.png`, [텍스트](../../experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt) |
| 5 | 그 "무언가"는 외부 호출이다 | 스레드 덤프에서 borrow가 아닌 나머지 10개 스레드의 스택 | **맞음**. 10개가 `NioSocketImpl.timedRead` ← `feign.SynchronousMethodHandler` ← `TossPaymentsGateway.approve` ← `PaymentService.payForRental` ← `InTransactionReturn.returnAndPay` ← `TransactionInterceptor`. PG 응답을 `@Transactional` 안에서 기다린다 | [텍스트](../../experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt) |
| 6 | 트레이스 하나로 인과를 묶을 수 있다 | 느린 반납 트레이스 (`{name=~"http post /experiments.*" && duration > 45s}`) | **맞음**. 50.6초짜리 반납: `connection` 스팬이 요청 전체를 덮고, `acquired`는 25.4초(앞 반납 10건이 놓기를 기다림), 그 뒤 쿼리 몇 ms, Feign `HTTP POST` 25.0초가 `connection` 스팬 **안**에 있고, `update` 쿼리와 커밋은 PG 응답 뒤 | `20261206-P13-tempo-exp02-return-trace-A.png` |
| 7 | 시간이 어디서 쓰였는지 전체 그림 | Pyroscope wall 프로파일 (반납 후 60초, 라벨 `run`) | **맞음**. Top Table을 `ConcurrentBag.borrow|SynchronousMethodHandler.invoke`로 거르면 60초 동안 커넥션 대기 2.63시간(스레드 수 × 시간, 전체 wall 4.03시간 중), PG 호출 7.7분. 요청 스레드 시간 대부분이 "커넥션을 기다림"에 쓰였다 | `20261206-P13-pyroscope-exp02-wall-A.png` |

> 틀린 가설도 지우지 않는다. 1·2·4번이 "쿼리 튜닝·스케일 업" 같은 엉뚱한 조치를 막는다.

## 4. 원인

- **무엇이**: 반납과 결제를 한 `@Transactional`(`InTransactionReturn.returnAndPay`)로 감쌌다. 결제 서비스는 "저장 → PG 호출 → 결과 저장"을 `TransactionRunner`(`TransactionTemplate`, 전파 REQUIRED) 구간으로 나눠 두었지만, 바깥 트랜잭션이 있으면 구간이 거기에 **합류**한다. 그래서 PG 승인(25초)을 기다리는 동안 반납 요청이 커넥션을 쥔 채 트랜잭션을 열어 둔다
- **왜 그 조건에서만**: PG가 느리고(25초), 동시 반납 수(20)가 풀 크기(10)보다 크다. 반납 10건이 커넥션 10개를 25초 쥐는 동안 나머지 반납 10건과 배경 요청 전부가 같은 풀에서 기다리고, 기다리는 요청이 요청 스레드 200개를 다 채운다. PG가 빠르면(평소 수백 ms) 같은 코드도 지표에 거의 드러나지 않는다
- **근거**: 위 표 3~7번. 캡처와 텍스트 근거는 6장

## 5. 조치

- 임시 조치 (운영이라면): 서킷 브레이커가 이미 느린 호출 비율로 열린다(반납 후 52초). 열린 뒤의 결제는 PG에 가지 않고(`NOT_SENT`) 미납으로 남으므로, 반납 흐름에서 결제를 떼는 근본 조치 전까지의 완화일 뿐이다. 풀을 키우는 것은 동시 반납 수가 풀보다 크면 같은 일이 반복된다
- 근본 해결: PG 호출을 트랜잭션 밖으로 (조건 B) + 반납 응답이 PG를 기다리지 않게 (조건 D, 현재 운영 코드). 선택 근거는 [EXP-02](../experiments/EXP-02-pg-call-in-transaction.md)와 ADR-0005
- 조치 후 같은 지표 (D, 같은 부하·같은 커밋): pending 0, Tomcat busy 최대 수 개, 주변 조회 p99 수 ms. `20261206-P13-grafana-exp02-hikari-D.png`, `20261206-P13-grafana-exp02-http-p99-D.png`

## 6. 캡처

실행 `20261206-155915-A`(조건 A) / `20261206-161336-D`(조건 D). 둘 다 2회차. 시간 범위는 모두 반납 30초 전 ~ 90초 뒤(2분), 빨간 상자는 반납 시각 ~ +55초. 부하: 주변 조회 20rps + 위치 보고 20rps + 반납 20건 동시, PG 지연 25초. 커밋 `a381b73`.

| 파일 | 시간 범위 | 보라는 것 |
|---|---|---|
| `../assets/captures/phase03/20261206-P13-grafana-exp02-http-p99-A.png` | 15:59:48 ~ 16:01:48 | 반납과 상관없는 주변 조회·위치 보고의 max가 반납과 같은 순간 30초로 뛴다 (첫 신호) |
| `../assets/captures/phase03/20261206-P13-grafana-exp02-hikari-A.png` | 같음 | pending 0 → 199, active 10/10 |
| `../assets/captures/phase03/20261206-P13-grafana-exp02-tomcat-A.png` | 같음 | 요청 스레드 busy 200/200 |
| `../assets/captures/phase03/20261206-P13-grafana-exp02-jvm-threads-A.png` | 같음 | TIMED_WAITING이 30 → 230으로 늘고 RUNNABLE은 크게 늘지 않는다 (CPU 문제가 아님) |
| `../assets/captures/phase03/20261206-P13-grafana-exp02-pg-activity-A.png` | 같음 | `idle in transaction` 10개가 약 25초씩 두 번 |
| `../assets/captures/phase03/20261206-P13-tempo-exp02-nearby-trace-A.png` | 16:00:43 요청 | 주변 조회 26.3초 중 커넥션 대기 26.3초, 쿼리 1ms 미만 |
| `../assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-A.png` | 16:00:18 요청 | `connection` 스팬 안의 커넥션 대기 25.4초와 Feign 25초 |
| `../assets/captures/phase03/20261206-P13-pyroscope-exp02-wall-A.png` | 16:00:18 ~ 16:01:18 | 커넥션 대기(`ConcurrentBag.borrow`) 2.63시간 vs PG 호출 7.7분 |
| `../assets/captures/phase03/20261206-P13-loki-exp02-hikari-timeout-A.png` | 16:00:38 ~ 16:01:08 | `Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=198)`와 trace_id 링크 |
| `../assets/captures/phase03/20261206-P13-grafana-exp02-circuit-A.png` | 같음 | 서킷이 반납 후 52초에 열림 (느린 호출 비율) |

텍스트 근거: [스레드 덤프 분류·대표 스택, pg_stat_activity 스냅숏, Hikari 시간 초과 로그, 끝난 뒤 DB](../../experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt)

## 7. 다음에 더 빨리 찾으려면

- 있었으면 좋았을 알림 (가이드 7장에 반영할 후보, 기준값은 가정)
  - `hikaricp_connections_pending > 0` 30초 지속: 이번에는 반납 후 2초 만에 199
  - PostgreSQL `idle in transaction` 트랜잭션 나이 > 5초 (`pg_stat_activity_max_tx_duration{state="idle in transaction"}`): DB는 한가한데 트랜잭션이 열려 있다는, 이 원인에 가장 직접적인 신호. C-NS·B-OSIV처럼 커밋 뒤에 커넥션만 쥐는 경우에는 `idle`로 보여 잡히지 않는다 (EXP-02)
  - PG 클라이언트 지연 p99 > 5초: 원인 쪽(외부)이 먼저 보인다
- 관측 도구에서 고칠 것
  - **관리 엔드포인트가 같은 요청 스레드 풀을 쓴다**: `/actuator/threaddump`가 Tomcat 작업 큐에서 기다려 장애 중에 늦게 찍혔다(시험 실행에서 +20초 덤프가 +51.8초). 운영이면 `management.server.port`로 관리 포트를 분리하거나 `jcmd`를 쓸 수 있게 해 둔다
  - **`@Async`로 넘어간 결제는 트레이스가 끊긴다** (조건 D): 결제의 SQL·Feign 스팬이 각각 부모 없는 트레이스로 남는다. 반납 → 결제를 한 트레이스로 보려면 실행기에 컨텍스트 전파(`ContextPropagatingTaskDecorator`)가 필요하다 (미검증)
  - HikariCP `leakDetectionThreshold`(예: 10초)를 켜면 커넥션을 오래 쥔 스레드의 스택이 로그로 남아 4·5번 가설을 스레드 덤프 없이 확인할 수 있다 (미검증, 실험에서는 켜지 않았다)
- 모니터링 가이드에 추가할 것: 결제 플레이북(5장)에 "반납과 상관없는 API까지 동시에 느려지면 커넥션 풀 → `idle in transaction` → 스레드 덤프의 외부 호출 순서로 본다"
