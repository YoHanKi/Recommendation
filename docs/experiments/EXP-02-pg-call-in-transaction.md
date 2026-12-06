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
- 반복: 조건마다 3회, 조건을 돌아가며 (A B C C-NS D B-OSIV) × 3. 보충 1회: A + PG 지연 35초(응답 시간 초과), A + 서킷 끔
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
- 런타임: eclipse-temurin 25.0.5.1 (G1, 힙 `MaxRAMPercentage=75`), Spring Boot 4.2.0, Spring Framework 7.1.0, Hibernate 7.4.15, HikariCP(풀 10), PostgreSQL 18, Pyroscope 자바 에이전트 2.9.2(wall + lock 10ms), k6 1.8.3, WireMock 3.13.2, grafana/otel-lgtm 0.42.0
- 데이터 규모: 회원·대여 22건(반납 20 + 워밍업 2), 대여와 상관없는 기기 50대
- 커밋: TBD
- 시드: 시드 데이터는 운영 API로 매번 새로 만든다 (가짜 값 `실험회원NN`). 무작위 요소는 위치 보고 좌표의 결정적 흔들림뿐이다

## 결과

TBD (측정 후)

## 해석

TBD

## 후속

TBD
