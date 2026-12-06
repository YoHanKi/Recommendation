# EXP-02. PG 호출과 DB 트랜잭션: 커넥션 풀 고갈

- Phase: 3 (관련 문제: P13 과부하 보호와 장애 격리, 결제 ADR-0005)
- 관련 결정: [ADR-0003](../adr/0003-pg-integration.md), [ADR-0005](../adr/0005-payment-reliability.md), 진단 [DIAG-01](../diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)
- 날짜: 2026-12-06
- 실험 도구: [`experiments/exp02-pg-in-tx/`](../../experiments/exp02-pg-in-tx/README.md)

## 가설

PG 승인 호출이 DB 트랜잭션 안에 있으면(A), PG가 25초 늦을 때 반납 요청이 커넥션을 25초씩 쥔다. 풀(10개)이 반납에 다 잡히면 반납과 상관없는 주변 조회·위치 보고도 커넥션을 기다리며 함께 멈춘다. 트랜잭션을 나누면(B) 반납 응답은 PG만큼 늦지만 커넥션은 PG를 기다리는 동안 풀에 돌아가 있어 다른 API는 영향을 받지 않는다. 운영 코드(D, `@Async` + AFTER_COMMIT)는 반납 응답도 PG를 기다리지 않는다.

조건별로 미리 적은 예상:

| 조건 | 예상 |
|---|---|
| A | 반납 25초(1차 10건) ~ 50초(2차 10건), 주변 조회·위치 보고 p99 수십 초, Hikari pending 급증, `idle in transaction` 10개 |
| B | 반납 약 25초, 주변 조회·위치 보고는 평소와 같음, pending 0 근처 |
| C | 스모크에서 결제가 저장되지 않았다 (리스너가 끝난 트랜잭션에 합류). 공식 측정으로 같은 결과인지, 원인이 무엇인지 확인 |
| C-NS | 반납이 PG를 기다리는 동안 보류된 반납 트랜잭션의 커넥션을 계속 쥔다 (추정). 그러면 A와 비슷하게 풀이 고갈되고, 결제 구간이 새 커넥션을 한 번 더 받아야 해서 A보다 나쁠 수도 있다 |
| D | 반납 수십 ms, 다른 API 영향 없음, 결제는 `@Async` 실행기에서 따로 |
| B-OSIV | OSIV가 켜져 있으면 요청이 끝날 때까지 EntityManager가 커넥션을 쥐므로 트랜잭션을 나눠도 A처럼 고갈된다 (추정) |

## 판단 기준 (측정 전에 정함)

- **격리**: 반납 구간에 주변 조회·위치 보고 p99가 평소(D) 수준에 머무는가. 1초 넘는 요청 수, 실패 수로 본다
- **원인 지표**: Hikari pending 최대, 획득 시간 초과 수, `idle in transaction` 세션 수, 요청 스레드가 어디서 기다리는가 (스레드 덤프)
- **결제 정합성**: 끝난 뒤 결제 상태 분포. 결제가 조용히 사라지는 조건(응답은 성공인데 결제 없음)은 지연보다 나쁜 결과로 본다
- 조건마다 3회, 같은 파라미터·같은 커밋. 표에는 3회의 중앙값과 범위(최소~최대)를 쓴다

## 설정

- 비교 대상

  | 조건 | 반납 흐름 | 코드 |
  |---|---|---|
  | A | 바깥 `@Transactional` 하나에 반납 + 결제. 결제 서비스의 구간 트랜잭션(`TransactionRunner`, REQUIRED)이 합류해 PG 호출이 트랜잭션 안에 들어간다 | `InTransactionReturn` |
  | B | 반납 커밋 → 같은 요청 스레드에서 결제 (구간별 트랜잭션, PG 호출은 트랜잭션 밖) | `SplitTransactionReturn` |
  | C | `@TransactionalEventListener(AFTER_COMMIT)` 리스너가 `@Async` 없이 결제 | `SyncAfterCommitPaymentListener` |
  | C-NS | C + 결제 호출을 `PROPAGATION_NOT_SUPPORTED`로 감쌈 (끝난 반납 트랜잭션을 보류) | `SuspendingAfterCommitPaymentListener` |
  | D | 운영 코드 그대로 (`RentalPaymentHandler`: `@Async` + AFTER_COMMIT) | 운영 반납 서비스 |
  | B-OSIV | B + `spring.jpa.open-in-view=true` | B와 같음 |

- 고정 조건: 반납 20건 동시(본 부하 시작 30초 뒤), 배경 트래픽 주변 조회 20rps + 위치 보고 20rps (일정 도착률, 150초), 가짜 PG 승인 지연 25초 (Feign 응답 대기 30초), Hikari 풀 10개·획득 대기 30초, Tomcat 요청 스레드 200개(기본값), 서킷 브레이커 운영 설정 그대로
- 측정 지표: 위 판단 기준
- 반복: 조건마다 3회, 조건을 돌아가며 (A B C C-NS D B-OSIV) × 3. 보충 각 1회: A + PG 지연 35초(응답 시간 초과), A + 서킷 끔(`CB=off`)
- 실행 명령:
  ```bash
  ./gradlew :apps:api:experimentBootJar && docker compose --profile experiment build api-exp
  SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh <A|B|C|C-NS|D|B-OSIV>
  SKIP_BUILD=1 PG_DELAY_MS=35000 experiments/exp02-pg-in-tx/run.sh A
  SKIP_BUILD=1 CB=off experiments/exp02-pg-in-tx/run.sh A
  node experiments/exp02-pg-in-tx/analyze.mjs experiments/exp02-pg-in-tx/runs/<run>...
  ```
- 원시 결과: `experiments/exp02-pg-in-tx/runs/<시각>-<조건>/` (git 제외), 실행별 요약 `experiments/exp02-pg-in-tx/results/runs.csv`

### 환경

- 머신: AMD Ryzen 9 8945HS (8C/16T) / RAM 32GB / Windows 11 Home
- 실행 위치: 모두 Docker Desktop(WSL2, 메모리 16GB) 리눅스 컨테이너. 실험 앱은 CPU 2 / 메모리 2GB 제한
- 런타임: eclipse-temurin 25.0.5.1 (G1, 힙 `MaxRAMPercentage=75`), Spring Boot 4.2.0, Spring Framework 7.1.0, Hibernate 7.4.15, HikariCP 7.1.0(풀 10), Resilience4j 2.4.0, PostgreSQL 18, Pyroscope 자바 에이전트 2.9.2(wall + lock 10ms), k6 1.8.3, WireMock 3.13.2, grafana/otel-lgtm 0.42.0
- 데이터 규모: 회원·대여 22건(반납 20 + 워밍업 2), 대여와 상관없는 기기 50대
- 커밋: `a381b73` (실험 코드·실행 스크립트는 `f4d20cb`, 그 뒤 커밋은 문서만)
- 시드: 시드 데이터는 운영 API로 매번 새로 만든다 (가짜 값 `실험회원NN`). 무작위 요소는 위치 보고 좌표의 결정적 흔들림뿐이다

## 결과

공식 측정: 조건 6개 × 3회(2026-12-06 15:37 ~ 16:42, 조건을 돌아가며), 보충 2회(16:42 ~ 16:49). 모두 커밋 `a381b73`(실험 코드는 `f4d20cb`와 같고 그 뒤는 문서만 바뀜, `meta.json`에 `-dirty` 없음). 칸은 **3회 중앙값 (최소~최대)**, 범위가 없으면 3회가 같다. 실행별 원본 숫자는 [`results/runs.csv`](../../experiments/exp02-pg-in-tx/results/runs.csv), 조건별 전체 표는 [`results/summary.md`](../../experiments/exp02-pg-in-tx/results/summary.md). k6 `dropped_iterations`는 20회 모두 0이다.

### 이용자가 겪는 것 (k6, 본 부하 150초 전체)

| 조건 | 반납 p50 | 반납 max | 반납 실패 | 주변 조회 p99 | 주변 조회 max | 주변 조회 1초 초과 / 실패 | 위치 보고 p99 | 위치 보고 max | 위치 보고 1초 초과 / 실패 |
|---|---|---|---|---|---|---|---|---|---|
| A | 25.0s (25.0~25.1) | 50.6s | 0 | 43.8s (43.8~44.3) | 45.5s (45.3~45.7) | 1,059 (1,058~1,075) / 5 (4~6) | 44.0s (44.0~44.1) | 45.9s (45.4~46.1) | 1,060 (1,058~1,077) / 3 |
| B | 25.1s (25.1~25.2) | 25.2s (25.2~25.3) | 0 | 9.6ms (8.5~12) | 80ms (72~90) | 0 / 0 | 29ms (28~33) | 135ms (119~161) | 0 / 0 |
| C | 33ms (23~33) | 92ms (37~119) | 0 | 7.9ms (7.8~11) | 77ms (62~123) | 0 / 0 | 21ms (20~21) | 114ms (99~127) | 0 / 0 |
| C-NS | 30.1s (30.0~30.1) | 30.2s (30.0~55.1) | **10** | 28.8s (28.7~28.8) | 30.1s | 637 (632~638) / 5 (4~5) | 28.7s (28.7~28.8) | 30.1s (30.0~30.2) | 637 (634~640) / 3 (1~5) |
| D | 23ms (21~28) | 77ms (47~111) | 0 | 8.3ms (7.2~8.5) | 54ms (49~69) | 0 / 0 | 22ms (20~28) | 127ms (115~168) | 0 / 0 |
| B-OSIV | 25.1s | 50.2s | 0 | 44.3s (44.2~44.3) | 45.7s (45.5~45.8) | 1,063 (1,057~1,064) / **90** | 44.3s (44.3~44.4) | 45.9s (45.5~46.1) | 1,062 (1,060~1,066) / **90** |

요청 수는 실행마다 주변 조회·위치 보고 각 약 3,000건, 반납 20건. 주변 조회 p50은 모든 조건에서 2.8~3.6ms다 (막히기 전·후의 요청이 대부분이라 중앙값에는 드러나지 않는다).

### 원인 지표 (서버·DB)

| 조건 | Hikari active max | pending max | 획득 시간 초과 | 획득 대기 max | 커넥션 사용 max | Tomcat busy max | 주변 조회 서버 max | `idle in transaction` max | 최장 트랜잭션 |
|---|---|---|---|---|---|---|---|---|---|
| A | 10 | 199 (198~199) | 8 (7~9) | 30.0s | 25.2s (25.1~25.2) | 200 | 30.0s (30.0~30.1) | 10 | 24.9s (24.8~25.0) |
| B | 2 (1~10) | 0 (0~12) | 0 | 83ms (75~146) | 128ms (116~138) | 22 (21~23) | 80ms (67~88) | 2 (1~8) | 0.0s |
| C | 1 (0~1) | 0 | 0 | 73ms (20~102) | 111ms (97~125) | 2 (0~3) | 76ms (19~121) | 3 (2~7) | 0.0s |
| C-NS | 10 | 209 | 35 (33~38) | 30.1s | 30.1s (30.0~55.1) | 200 | 30.1s | 5 (4~7) | 0.1s |
| D | 2 (1~2) | 0 | 0 | 28ms (25~95) | 125ms (113~167) | 2 (0~2) | 19ms (19~25) | 1 (1~2) | 0.0s |
| B-OSIV | 10 | 199 | 189 | 30.2s (30.1~30.2) | 25.1s | 200 | 30.2s | 6 (5~7) | 0.1s |

- B의 pending 최대 12(3회 중 1회)는 반납 20건이 동시에 첫 DB 구간에 들어간 순간(1초 샘플 1개)이다. PG를 기다리는 동안에는 0이다
- `idle in transaction`과 최장 트랜잭션은 `pg_stat_activity` 1초 스냅숏(`application_name = whik-api-exp`) 기준이다

### 요청 스레드가 어디서 기다리나 (스레드 덤프, 반납 후 +20초, jcmd)

| 조건 | 요청 스레드 | 커넥션 대기 (`ConcurrentBag.borrow`) | 그중 보류된 커넥션을 쥔 채 | PG 응답 대기 (Feign 소켓 읽기) | 유휴 |
|---|---|---|---|---|---|
| A | 200 | 190 | 0 | 10 | 0 |
| B | 24~25 | 0 | 0 | 20 | 4 (4~5) |
| C | 20~22 | 0 | 0 | 0 | 22 (20~22) |
| C-NS | 200 | 200 | **10** | 0 | 0 |
| D | 20~22 | 0 | 0 | 0 (결제는 `task-*` 스레드) | 21 (20~22) |
| B-OSIV | 200 | 190 | 0 | 10 | 0 |

+5초·+35초 덤프는 [`results/summary.md`](../../experiments/exp02-pg-in-tx/results/summary.md). A·B-OSIV는 +35초에도 같고(2차 반납이 PG 대기), C-NS는 +35초에 모두 유휴다(30초 시간 초과로 풀린 뒤).

### 결제·서킷 (끝난 뒤, 반납 약 120초 뒤. 결제·대여 수에는 워밍업 2건이 들어 있다)

| 조건 | 결제 상태 (3회) | 대여 상태 | 서킷 | 거부 호출 |
|---|---|---|---|---|
| A | APPROVED 22 (3회 같음) | PAID 22 | 반납 후 52초에 열림 → 끝에 HALF_OPEN | 0 |
| B | APPROVED 22 | PAID 22 | 반납 후 27초에 열림 | 0 |
| C | **APPROVED 2, IN_PROGRESS 1** (3회 같음). 모두 누락 결제 스캔이 만든 것이고, 워밍업 반납 2건도 반납 경로로는 결제되지 않았다 | **ENDED 20**, PAID 2 | 닫힘 | 0 |
| C-NS | APPROVED 4~5, IN_PROGRESS 1 (워밍업 2건 포함. 나머지는 교착이 풀린 뒤의 결제와 누락 결제 스캔, 나눠 세지 않음) | **ACTIVE 10**, ENDED 7~8, PAID 4~5 | 닫힘 | 0 |
| D | APPROVED 20~21, IN_PROGRESS 1, READY 0~1 | PAID 20~21, ENDED 1~2 | 반납 후 51~52초에 열림 | 2~4 (`NOT_SENT`) |
| B-OSIV | APPROVED 22 | PAID 22 | 반납 후 52초에 열림 | 0 |

### 보충 실행 (각 1회)

| 실행 | 반납 | 주변 조회 p99 / max / 실패 | 획득 시간 초과 | 결제 (끝난 뒤) |
|---|---|---|---|---|
| A + 서킷 끔 (`CB=off`) | p50 25.0s, max 50.5s, 실패 0 | 43.8s / 46.2s / 2 | 6 | APPROVED 22 |
| A + PG 지연 35초 | 1차 10건 200(30.2초), **2차 10건 500(30초)** | 29.0s / 30.2s / 11 | 31 | APPROVED 2(워밍업), **FAILED 10**, 대여 **ACTIVE 10**, PAYMENT_FAILED 10 |

- 서킷을 꺼도 A의 결과는 같다. 이 실험에서 서킷은 고갈에 영향을 주지 않았다 (아래 해석)
- PG 지연이 Feign 응답 대기(30초)를 넘으면: 1차 반납은 PG 호출이 30초에 시간 초과로 끝나(트레이스의 Feign 스팬 30.0초, 예외) 결과 모름(UNKNOWN)으로 커밋되고 200으로 응답한다. 그 30초 동안 커넥션을 쥐었으므로 2차 반납 10건은 커넥션 획득 대기(30초)를 넘겨 **반납 자체가 500으로 실패**하고 대여가 진행 중으로 남는다(요금이 계속 오른다). UNKNOWN 결제는 대사 배치가 가짜 PG의 주문 조회(항상 404)를 보고 거절(FAILED)로 정리했다. **실제 PG라면 승인된 주문을 찾았을 것이므로 이 FAILED는 가짜 PG의 결과다.** 실제와 같은 것은 "반납 실패 10건"과 "결과 모름 10건"까지다

### k6와 서버 지표의 차이 (A 2회차)

- 주변 조회 k6 max 45.5초, 서버 max 30.0초. 주변 조회·위치 보고 중 **691건**이 서버가 낼 수 있는 최대(30.2초)보다 오래 걸렸고, 모두 반납 후 4~22초에 시작했다(그때 Tomcat busy 200)
- 부하 생성기: k6 컨테이너 CPU는 1~2초 샘플 최대 62%, 실행별 95분위 16% 이하, 메모리 최대 552MiB (`docker-stats.csv`, 20회). VU 최대 약 1,810 / 2,000

### 캡처

공통: 커밋 `a381b73`, 각 조건 2회차 실행(`20261206-155915-A`, `-160245-B`, `-160618-C`, `-160951-C-NS`, `-161336-D`, `-161715-B-OSIV`). 대시보드 캡처는 모두 같은 크기(1400×460, 개요는 1600×1560)·같은 상대 시간 범위(반납 30초 전 ~ 90초 뒤, 2분)이고 빨간 상자는 반납 시각 ~ +55초다. 부하는 주변 조회 20rps + 위치 보고 20rps + 반납 20건 동시, PG 지연 25초. 찍은 명령: `node experiments/exp02-pg-in-tx/capture-run.mjs <run> --only ...` (`shots.json`).

| 파일 (`../assets/captures/phase03/`) | 시간 범위 | 보라는 것 |
|---|---|---|
| `20261206-P13-grafana-exp02-overview-A.png` / `-overview-D.png` | A 15:59:48~16:01:48 / D 16:14:19~16:16:19 | 같은 부하에서 A는 패널 10개가 반납 구간에 함께 무너지고 D는 평소와 같다 |
| `20261206-P13-grafana-exp02-hikari-{A,B,C,C-NS,D,B-OSIV}.png` | 각 2분 | pending: A·C-NS·B-OSIV 약 200, B·C·D 0. 세로축 범위가 조건마다 다르다 (Grafana 자동) |
| `20261206-P13-grafana-exp02-http-p99-{A,B,C,C-NS,D,B-OSIV}.png` | 각 2분 | 반납과 상관없는 주변 조회·위치 보고의 서버 max: A 30초, D 19ms |
| `20261206-P13-grafana-exp02-pg-activity-{A,B,C-NS,D,B-OSIV}.png` | 각 2분 | `idle in transaction` 10개 띠가 A에만 있다. C-NS·B-OSIV는 커넥션을 쥐어도 `idle` |
| `20261206-P13-grafana-exp02-tomcat-{A,B,C-NS,D}.png`, `-jvm-threads-A.png` | 각 2분 | 요청 스레드 200개가 다 차는 조건(A·C-NS)과 반납 수만큼만 쓰는 조건(B 약 20) / A의 TIMED_WAITING 증가 |
| `20261206-P13-grafana-exp02-timeouts-{A,B-OSIV}.png` | 각 2분 | 획득 시간 초과 누적: A 9, B-OSIV 189 |
| `20261206-P13-grafana-exp02-circuit-{A,D}.png` | 각 2분 | 서킷이 반납 후 52초(A)·51초(D)에 열림. A는 이미 모든 PG 호출이 나간 뒤 |
| `20261206-P13-grafana-exp02-async-executor-D.png` | 2분 | D의 `@Async` 실행기: active 8, 대기열이 25초 단위로 줄어든다 |
| `20261206-P13-tempo-exp02-return-trace-A.png` | 16:00:18 요청 (50.6초) | `connection` 스팬의 커넥션 대기 25.4초와 그 안의 Feign 25초 |
| `20261206-P13-tempo-exp02-nearby-trace-A.png` | 16:00:43 요청 (26.3초) | 주변 조회도 커넥션 대기 26.3초, 쿼리는 1ms 미만 |
| `20261206-P13-tempo-exp02-return-trace-C-NS.png` | 16:11:09 요청 (30.0초) | 첫 `connection`이 커밋(12ms) 뒤에도 30초 열려 있고, 두 번째 `connection`이 30초 기다리다 실패 |
| `20261206-P13-tempo-exp02-return-trace-B-OSIV.png` | 16:18:28 요청 (25.1초) | 반납 커밋(19ms)·결제 준비 커밋(35ms) 뒤에도 커넥션이 요청 끝까지 열려 있고 Feign 25초가 그 안에 있다 |
| `20261206-P13-tempo-exp02-return-trace-D.png` | 16:14:49 요청 (28ms) | 반납은 커밋하고 바로 끝난다 |
| `20261206-P13-tempo-exp02-search-D.png` | 반납 전후 2분 | 결제 PG 호출이 반납과 다른 부모 없는 트레이스로, 8건씩 25초 간격으로 나간다 |
| `20261206-P13-pyroscope-exp02-wall-A.png` / `-wall-D.png` | 반납 ~ +60초 | wall 시간: A는 `ConcurrentBag.borrow` 2.63시간(스레드×시간) vs Feign 7.7분, D는 borrow 없음·Feign 6.9분 |
| `20261206-P13-loki-exp02-hikari-timeout-{A,C-NS,B-OSIV}.png` | 반납 +20~50초 | `Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=…)`와 trace_id 링크 |

텍스트 근거 (`experiments/exp02-pg-in-tx/results/evidence/`): 조건별 스레드 덤프 분류·대표 스택, `pg_stat_activity` 스냅숏, Hikari 시간 초과 로그, 끝난 뒤 DB(`<조건>-<run>.txt`), C의 결제 유실 근거(`C-payment-lost.txt`: 트레이스 SQL, afterCompletion 예외 로그 20줄과 스택).

## 해석

### 가설은 맞았나

- **A(PG 호출이 트랜잭션 안)**: 맞았다. 반납 10건이 커넥션 10개를 PG 응답(25초) 동안 쥐고, 나머지 반납 10건과 배경 요청이 모두 같은 풀에서 기다린다. 반납과 상관없는 주변 조회·위치 보고도 p99 44초, 1초 넘은 요청이 각각 1천 건 넘게 생겼다. 예상과 다른 점은 pending이 10~30이 아니라 199까지 오른다는 것: 풀이 아니라 **요청 스레드 200개가 상한**이다(기다리는 요청이 스레드를 다 채운다). 그리고 획득 시간 초과(30초)는 몇 건뿐이었다. PG 지연(25초)이 획득 대기 상한(30초)보다 짧아서, 앞 반납이 25초 만에 커넥션을 놓으면 대부분의 대기자가 30초 전에 받는다. **PG 지연이 30초를 넘으면 그림이 달라진다** (아래 보충 실행)
- **B(분리, 요청 스레드에서 동기)**: 맞았다. 반납 응답은 PG만큼(25초) 늦지만 커넥션은 PG를 기다리는 동안 풀에 돌아가 있고(active 중앙값 2, pending 0. 3회 중 1회만 반납 20건이 동시에 첫 DB 구간에 들어간 1초 동안 active 10·pending 12), 주변 조회·위치 보고는 D와 같은 수준이다. 반납 20건이 요청 스레드 20개를 25초 쥐는 것(Tomcat busy 최대 22, 범위 21~23)은 남는다. 동시 반납이 요청 스레드 수에 가까워지면 같은 문제가 스레드 풀에서 생긴다 (이 실험에서는 재지 않음)
- **C(@Async 없는 AFTER_COMMIT 리스너)**: 가설(커넥션 점유)이 아니라 **결제 유실**이 나왔다. 반납은 수십 ms에 200으로 끝나고, 3회 모두 반납 경로로는 결제가 하나도 저장되지 않았다 (워밍업 2건 포함. 끝에 남은 결제 3건은 1분 뒤 누락 결제 스캔이 만든 것). 아래 "C: 결제가 조용히 사라지는 이유"
- **C-NS(C + NOT_SUPPORTED)**: 커넥션을 쥔다는 예상은 맞았고, 결과는 예상보다 나빴다. **커넥션 풀 교착(pool deadlock)**: 반납 10건이 보류된 커넥션 10개를 쥔 채 결제 구간용 두 번째 커넥션을 기다리고, 줄 커넥션이 없어 아무도 진행하지 못한다. 30초 획득 시간 초과로 풀릴 때까지 PG 호출은 한 건도 나가지 않았다. 반납 일부는 실패 응답(500)을 받고 대여가 진행 중(ACTIVE)으로 남았다. 아래 "C-NS: 커밋 뒤에도 커넥션을 놓지 않는 이유"
- **D(운영 코드, @Async + AFTER_COMMIT)**: 맞았다. 반납 수십 ms, 다른 API 영향 없음, pending 0. 대신 결제는 `@Async` 실행기(스레드 8개)에서 8건씩 차례로 25초씩 걸려 마지막 결제는 반납 후 약 75초에 끝나고, 그 사이 서킷이 열려 일부는 PG에 가지 못했다(`NOT_SENT`). 아래 "D와 서킷 브레이커"
- **B-OSIV**: 맞았다(트랜잭션을 나눠도 A처럼 고갈). 예상과 다른 점은 A보다 **획득 시간 초과가 훨씬 많다**(A 8건(7~9) vs B-OSIV 3회 모두 189건, 주변 조회·위치 보고 실패도 각 90건)는 것. 아래 "B-OSIV"

### C: 결제가 조용히 사라지는 이유

Spring Framework 7.1.0, Hibernate 7.4.15 소스와 이 실험의 트레이스·로그로 확인했다 ([텍스트 근거](../../experiments/exp02-pg-in-tx/results/evidence/C-payment-lost.txt)).

```mermaid
sequenceDiagram
    participant R as ReturnService (@Transactional)
    participant TM as JpaTransactionManager
    participant L as AFTER_COMMIT 리스너
    participant P as PaymentService (TransactionRunner, REQUIRED)
    participant H as Hibernate 세션
    R->>TM: commit
    TM->>H: doCommit (DB 커밋 끝)
    TM->>TM: triggerAfterCommit
    TM->>L: triggerAfterCompletion(COMMITTED) → 리스너 실행
    Note over TM,H: EntityManagerHolder·커넥션이 아직 스레드에 묶여 있고<br/>isTransactionActive()도 true (정리는 리스너가 끝난 뒤)
    L->>P: payForRental
    P->>TM: getTransaction(REQUIRED) → "진행 중"으로 보고 합류 (새 트랜잭션 아님)
    P->>H: persist(Payment) → 트랜잭션 진행 중이 아니라 IDENTITY INSERT 지연, id = 0
    P->>TM: 구간 "커밋" → 합류한 것이라 아무것도 커밋·flush하지 않음
    P->>H: findById(0) → 없음 → PAYMENT_NOT_FOUND
    L-->>TM: 예외
    TM->>TM: TransactionSynchronizationUtils가 로그만 남기고 삼킴
    TM->>TM: cleanupAfterCompletion (EntityManager·커넥션 정리, 지연된 INSERT는 버려짐)
    R-->>R: 반납 응답 200
```

- `TransactionalApplicationListenerSynchronization.PlatformSynchronization.afterCompletion`이 AFTER_COMMIT 리스너를 부른다. `AbstractPlatformTransactionManager.processCommit`의 순서는 `doCommit` → `triggerAfterCommit` → `triggerAfterCompletion`(리스너) → `cleanupAfterCompletion`(자원 정리)이다. 스레드 덤프·로그 스택에서도 `processCommit:838` → `triggerAfterCompletion` → 리스너 → `PaymentService`로 이어진다
- 리스너 안의 `TransactionTemplate`(REQUIRED)은 `JpaTransactionObject.hasTransaction()`(홀더가 있고 `isTransactionActive()`)이 참이라 기존 트랜잭션에 **합류**한다. 합류한 구간은 커밋해도 DB에 아무것도 하지 않는다
- 반납 트레이스의 SQL 스팬: 반납 쿼리와 `commit` 이벤트 뒤에 `select ... from payments where rental_id=?`와 `select ... from payments where id=?` 두 개만 있고 **`insert into payments`가 없다**. Hibernate는 트랜잭션이 진행 중이 아니면(`!isTransactionInProgress()`) IDENTITY 키 엔티티의 INSERT를 미룬다(`AbstractSaveEventListener`). 결제 엔티티의 id는 기본값 0으로 남고 `findById(0)`이 비어 `PAYMENT_NOT_FOUND`
- 예외는 `TransactionSynchronizationUtils.invokeAfterCompletion`이 `TransactionSynchronization.afterCompletion threw exception`으로 **로그만 남기고 삼킨다**(문서: "logged but not propagated"). Loki에 반납 20건마다 1줄씩 20줄, 반납 응답은 모두 200
- Spring 문서도 경고한다: `@TransactionalEventListener` "the transaction will have been committed or rolled back already, but the transactional resources might still be active and accessible. As a consequence, any data access code triggered at this point will still "participate" in the original transaction, but changes will not be committed". `TransactionSynchronization.afterCommit`은 "Use `PROPAGATION_REQUIRES_NEW` for any transactional operation that is called from here"라고 권한다
- 끝난 뒤의 결제 3건(APPROVED 2, IN_PROGRESS 1)은 모두 누락 결제 스캔이 만든 것이다. 스캔 트레이스(2회차, 반납 후 73초 시작)에서 한 스레드가 대여를 하나씩 결제하며 PG 호출(25초)이 차례로 3번 나간다. 워밍업 반납 2건도 반납 경로로는 결제되지 않았다. 즉 **안전망이 결국 메우지만 한 건에 25초씩 차례로라 반납 20건이면 8분 넘게 걸린다** (20 × 25초 = 500초, 계산값)
- 의미: 같은 코드에서 `@Async` 하나를 빼는 리팩터링이 테스트 없이 들어가면, 응답은 성공·지표는 정상인데 결제만 사라진다. 지연보다 나쁜 실패다 (판단 기준 "결제 정합성")

### C-NS: 커밋 뒤에도 커넥션을 놓지 않는 이유

- `PROPAGATION_NOT_SUPPORTED`는 끝난 반납 트랜잭션을 **보류(suspend)**한다. `JpaTransactionManager.doSuspend`는 `EntityManagerHolder`·`ConnectionHolder`를 스레드에서 떼어 `SuspendedResourcesHolder`에 담을 뿐 커넥션을 풀에 돌려주지 않는다
- Spring은 Hibernate에 `hibernate.connection.handling_mode=DELAYED_ACQUISITION_AND_HOLD`를 넣는다(`HibernateJpaVendorAdapter`). 커넥션은 트랜잭션이 아니라 **EntityManager(세션)가 닫힐 때** 반납된다. 반납 트랜잭션의 EntityManager는 리스너가 끝난 뒤 `cleanupAfterCompletion`에서 닫힌다
- 그래서 리스너가 도는 동안 반납 한 건이 커넥션을 두 개 쓴다: 보류된 반납 커넥션 + 결제 구간마다 새로 받는 커넥션. 트레이스에서 첫 `connection` 스팬은 `commit` 이벤트(약 12ms) 뒤에도 30초 동안 이어지고, 두 번째 `connection` 스팬은 30초 기다리다 예외로 끝난다
- 동시에 리스너에 들어간 반납 수가 풀 크기(10) 이상이면 **교착**이다. 스레드 덤프(+5초, +20초)에서 `ConcurrentBag.borrow`에 있는 스레드 중 10개는 스택에 `SuspendingAfterCommitPaymentListener`가 있다 = 커넥션을 쥔 채 커넥션을 기다린다. 30초 획득 시간 초과가 유일한 탈출구다
- PostgreSQL에서 보류된 커넥션은 커밋이 끝났으므로 `idle`이다. `idle in transaction`은 결제 구간이 짧게 여는 것뿐이고(최대 5, 범위 4~7) 최장 트랜잭션 0.1초. **DB 지표만 보면 이상이 없다.** Hikari 지표, 스레드 덤프, 트레이스의 `connection` 스팬 길이로만 보인다
- REQUIRES_NEW(Spring 권장)도 같은 이유로 커넥션 두 개를 쓴다 (보류 + 새 트랜잭션). 결제 호출 전체를 REQUIRES_NEW로 감싸면 거기에 PG 호출까지 들어가 A와 같아진다. 리스너에서 동기로 DB 작업을 하는 한 "커밋 뒤에도 커넥션 하나를 더 쥔다"는 점은 피할 수 없다 (REQUIRES_NEW는 재지 않음, 추정)

### D와 서킷 브레이커

- 반납 응답은 PG를 기다리지 않는다. 결제는 `applicationTaskExecutor`(Spring Boot 기본: 코어 8, 대기열 무제한)에서 돈다. 20건이면 8건씩 25초 단위로 나간다: PG 호출(Feign 스팬) 시작이 반납 후 0초에 8건, 25~26초에 8건, 50~51초에 2~3건 (D 1·2회차, Tempo 검색). 마지막 묶음은 반납 후 약 75초에 끝난다. 실행기 대기열 최대값은 결제 외 이벤트(구역 위반 처리 등 다른 `@Async` 처리기)를 포함한 값이다
- 서킷(느린 호출 10초 이상 80%, 최소 10건, 창 20건)은 두 번째 묶음 8건이 느린 호출로 기록된 시점(반납 후 51~52초, 누적 16건)에 열린다. 첫 묶음만으로는 최소 호출 수(10)에 못 미친다. 열린 뒤 시작한 결제는 PG에 가지 않고 `NOT_SENT`로 남는다(`CallNotPermittedException`, 거부 호출 2~4건). 끝난 뒤 결제가 `APPROVED`가 아닌 것(`IN_PROGRESS`·`READY`)은 이것과 누락 결제 스캔의 재시도다. 운영에서는 대사·누락 스캔이 나중에 메운다 (이번 실행 시간 안에서는 확인하지 않음)
- A·B·B-OSIV도 서킷이 열렸지만(A·B-OSIV 반납 후 약 52초, B 약 27초) 결제는 모두 승인됐다. 반납 20건이 거의 동시에 PG를 불러 모든 호출이 서킷이 열리기 전에 통과했기 때문이다. 즉 **서킷은 이 실험에서 커넥션 풀 고갈을 막지 못했다**: 열리는 판단은 느린 호출이 끝난 뒤에야 가능하고(25초 뒤), 그때는 이미 풀이 25초 동안 막혀 있었다
- **D의 트레이스는 끊긴다**: 결제의 SQL·Feign 스팬이 반납 트레이스에 붙지 않고 각각 부모 없는 트레이스(`connection`, `HTTP POST`)로 남는다. `@Async` 실행기에 관측 컨텍스트가 전파되지 않기 때문이다 (`ContextPropagatingTaskDecorator` 등으로 해결 가능, 미검증)

### B-OSIV

- 트레이스에서 반납의 `connection` 스팬 하나에 `commit` 이벤트가 여러 번(반납 19ms, 결제 구간 28·35ms, 결과 반영 25.05초) 찍히고, 커넥션은 요청 끝(25.05초)까지 이어진다. 트랜잭션은 구간마다 끝나지만 커넥션은 하나를 계속 쓴다. `OpenEntityManagerInViewInterceptor`가 요청 시작에 EntityManager를 스레드에 묶고 요청 끝에 닫으므로, `DELAYED_ACQUISITION_AND_HOLD`에서는 처음 받은 커넥션을 요청이 끝날 때까지 쥔다. 트랜잭션을 나눠도(PG 호출이 트랜잭션 밖이어도) 커넥션은 PG를 기다리는 동안 놓이지 않는다
- C-NS와 같이 PostgreSQL에서는 `idle`로 보인다(`idle in transaction` 최대 6, 범위 5~7). Spring Boot는 `spring.jpa.open-in-view`를 따로 설정하지 않으면 켜고 기동 때 경고를 남긴다. 이 저장소는 `false`로 둔다
- A보다 획득 시간 초과가 많은 이유 (일부 추정): 반납 2차 10건이 커넥션을 받는 시각이 다르다. B-OSIV에서는 1차 반납이 커넥션을 놓은 직후(반납 후 25.10~25.12초) 2차 10건이 한꺼번에 받아 다시 25초 쥐었고, 그 사이 기다리던 배경 요청이 30초를 넘겨 실패했다. A에서는 2차 반납 절반이 25.04초, 나머지가 약 25.5초에 받아, 그 사이 0.5초 동안 기다리던 배경 요청이 커넥션을 돌려 썼다. 왜 A에서 2차 반납의 획득이 나뉘는지는 확인하지 못했다(HikariCP 핸드오프 순서와 관련된 것으로 보임, 미검증)

### k6가 본 지연과 서버 지표의 차이

- A에서 k6가 본 주변 조회 최대는 약 45.5초인데 서버 지표(`http.server.requests` max)는 30.0초다. 서버 쪽 시간은 Hikari 획득 대기 상한(30초)으로 묶인다
- 차이는 **Tomcat 작업 큐**에서 기다린 시간으로 본다 (추정, 간접 근거). Spring Boot 4.2 기본값(`TomcatServerProperties`): `threads.max` 200, `max-connections` 8192, `accept-count` 100, `threads.max-queue-capacity` `Integer.MAX_VALUE`. 연결은 받아들이지만(8192까지) 요청 스레드 200개가 다 막히면 요청 처리 작업은 실행기 큐에서 스레드를 기다린다. `http.server.requests` 타이머는 요청 스레드가 필터를 시작할 때 시작하므로 큐 대기 시간은 들어가지 않는다
- 근거: A 2회차에서 주변 조회·위치 보고 중 691건이 서버가 낼 수 있는 최대(30.2초)보다 오래 걸렸고, 모두 반납 후 4~22초에 시작했다 (그때 Tomcat busy 200). 반납 전과 D에서는 이런 요청이 없다. Tomcat 실행기 큐 길이는 지표로 나오지 않아 직접 재지 못했다 (`tomcat_connections_current`는 k6 VU가 연 keep-alive 연결 수라 모든 조건에서 약 2,021로 같았다. 큐 길이의 근거가 아니다)
- 운영 의미: 서버 지표만 보면 최악 지연을 15초 이상 과소평가한다. 클라이언트(또는 로드밸런서) 쪽 지연을 함께 봐야 한다

### 결과를 흔들 수 있는 요인

- 가짜 PG(WireMock)의 고정 지연 25초. 실제 PG 장애는 지연이 고르지 않고, 연결 거부·5xx가 섞인다
- 한 호스트(Windows + Docker Desktop 27.3.1 WSL2)에서 앱·DB·부하 생성기·관측 백엔드가 같이 돈다. 앱은 CPU 2 / 메모리 2GB로 묶었다. k6는 CPU 샘플 최대 62%, 실행별 95분위 16% 이하, 메모리 최대 552MiB로 병목이 아니었다. 막혀 있는 동안 앱 CPU는 5~35%(200% 기준)였다
- 부하는 반납 20건 동시 + 배경 40rps 한 가지. 동시 반납 수·풀 크기·PG 지연·획득 대기 시간의 비율이 바뀌면 숫자(특히 시간 초과 수)는 크게 달라진다. 결론(어느 조건이 격리되는가)은 비율이 바뀌어도 유지될 것으로 보지만 재지 않았다
- 1·2회차 실행 중 같은 호스트에서 캡처 도구(Chromium)를 몇 번 돌렸다(캡처 설정 시험). 3회의 범위가 좁아 영향은 작다고 보지만 따로 재지 않았다
- 지표는 1초 간격, `pg_stat_activity`도 1초 스냅숏이라 1초보다 짧은 현상은 놓친다. 스레드 덤프는 실행마다 3장(±1초)
- 실험 앱 시계열에 `instance` 라벨이 없어 재기동한 실행들의 지표가 한 시계열에 이어진다. 분석은 실행마다 시작~끝 시각으로 잘라 본다 (`analyze.mjs`)

## 후속

- ADR(PG 호출과 트랜잭션 경계, 반납 → 결제 연결 방식)에서 이 결과를 근거로 쓴다: 트랜잭션 밖 PG 호출(B 이상)은 필수, 반납 응답 분리(D)는 반납 지연과 요청 스레드 점유를 없애지만 실행기 크기·서킷과 함께 설계해야 한다
- `@Async` 없는 AFTER_COMMIT 리스너에서 DB를 쓰는 코드를 막는 테스트 또는 규칙 (C의 조용한 유실)
- `@Async` 실행기 크기·대기열 상한과 결제 지연(D에서 마지막 결제 약 75초), 서킷이 열린 뒤 `NOT_SENT` 결제가 메워지는 시간 측정 (메모리 가이드 M1)
- 관측: 실행기 컨텍스트 전파(D의 끊긴 트레이스), 관리 포트 분리, `idle in transaction` 나이 알림, HikariCP `leakDetectionThreshold`
- B의 요청 스레드 점유: 동시 반납이 요청 스레드 수에 가까울 때
- B-OSIV에서 획득 시간 초과가 A보다 많은 이유 (HikariCP 핸드오프 순서)

## 부록: 사용 안내용 실행 (20261206-190608-A)

Grafana(otel-lgtm) 사용 안내 캡처(`../assets/captures/phase03/20261206-guide-*.png`, `shots-lgtm-guide.json`)를 찍으려고 조건 A를 한 번 더 돌린 실행이다. 공식 측정(3회 반복)이 아니어서 위 결과 표에는 넣지 않았다. 사용 안내 글의 숫자는 이 실행에서 나왔다.

- 커밋 `32c08d1`(`-dirty` 없음). 공식 측정 `a381b73`과 `apps/`는 같고, 메모리 관측 옵션은 모두 껐다
- 화면 구간 2026-12-06 19:06:30~19:09:30 KST, 반납 20건 19:07:13. Diff flame graph의 Baseline은 공식 D 실행 `20261206-163506-D`의 반납 ~ +60초
- 값 전체와 조회 방법: [`results/guide-run-20261206-190608-A.md`](../../experiments/exp02-pg-in-tx/results/guide-run-20261206-190608-A.md), 다시 뽑는 스크립트 `guide-values.mjs`

| 항목 | 값 | 출처 |
|---|---|---|
| Hikari pending max | 199 | `analysis.json`, Prometheus |
| 획득 시간 초과 | 6 (공식 A는 8, 7~9) | `analysis.json`, Prometheus |
| `idle in transaction` max | 10 | `analysis.json`(1초 스냅숏), Prometheus |
| Tomcat busy max / max | 200 / 200 | `analysis.json`, Prometheus |
| 가장 긴 반납 트레이스 / 그 안의 `HTTP POST` | 50.78s / 25.02s (`acquired` +25.7s) | Tempo |
| 획득 시간 p99 `[1m]` / `[5s]` | 28.7s / 34.3s | Prometheus |
| 주변 조회 서버 p99 `[1m]` / 5xx 비율 | 30.4s / 0.0144 | Prometheus |
| PG(Feign) 승인 p99 `[1m]` | 28.6s | Prometheus |
| timed-waiting 스레드 max | 229 | Prometheus |
| 힙 G1 Old Gen max / GC 멈춤 max(G1 Young) | 170,393,600B / 85ms | Prometheus |
| 가장 오래 열린 트랜잭션 (`idle in transaction`) | 24.9s | Prometheus (postgres-exporter) |
| 락 accesssharelock max | 316 | Prometheus (postgres-exporter) |
| 획득 시간 초과 로그 | 6줄, 19:07:43~19:07:48 | Loki |
| wall 합계 / `ConcurrentBag.borrow` (반납 ~ +60초) | 4.00시간 / 2.34시간 (58.5%), D는 0% | Pyroscope |
| 대시보드 패널 수 | 17 | Grafana API |
