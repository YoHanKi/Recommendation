# PG가 25초 늦었을 뿐인데 주변 킥보드 조회가 44초 걸렸다 (feat. 커넥션 풀)

> 한 줄 요약: 결제 승인(PG) 호출을 반납 트랜잭션 안에 두면, PG가 느려지는 순간 반납과 아무 상관 없는 지도 조회까지 수십 초씩 멈춘다. 직접 재현해 보니 여기까지는 예상대로였다. 예상 밖이었던 건 '고친 버전'들이다. 커밋 뒤로 뺐더니 결제가 조용히 사라졌고, 그걸 막으려고 전파 옵션을 바꿨더니 커넥션 풀이 교착에 빠졌고, 트랜잭션을 제대로 나눴는데도 OSIV 하나 때문에 처음과 똑같이 막혔다.

## TL;DR

| 반납 → 결제 연결 방식 | 주변 조회 p99 | 무슨 일이 있었나 |
|---|---|---|
| A. 반납과 결제를 `@Transactional` 하나로 감쌈 | **43.8초** | Hikari 대기 199, 요청 스레드 200개 중 190개가 커넥션 대기 |
| B. 트랜잭션을 나누고 같은 요청 스레드에서 결제 | 9.6ms | 반납 응답만 25초 걸린다 |
| C. `@Async` 없는 AFTER_COMMIT 리스너 | 7.9ms | 반납 20건 모두 200인데 반납 경로로 저장된 결제는 0건 (3회 모두) |
| C-NS. C + `PROPAGATION_NOT_SUPPORTED` | 28.8초 | 커넥션 풀 교착. 반납 10건이 500으로 실패 |
| B-OSIV. B + OSIV 켬 | **44.3초** | 획득 시간 초과 189건 (A는 8건) |
| D. 운영 코드 (`@Async` + AFTER_COMMIT) | 8.3ms | 반납 23ms. 결제는 실행기 스레드 8개로 차례로 나가고, 서킷이 열린 뒤 2~4건은 PG에 가지 못했다 |

가짜 PG 승인 지연 25초, Hikari 풀 10개, 반납 20건 동시 + 배경 트래픽 40rps, 조건마다 3회 중앙값이다 ([EXP-02](../docs/experiments/EXP-02-pg-call-in-transaction.md)).

결론: 운영 코드(D)를 유지한다. 다만 "PG 호출은 트랜잭션 밖에서"는 출발점일 뿐이었다. 트랜잭션이 언제 끝나는지와 커넥션이 언제 풀로 돌아가는지는 다른 질문이고, 이번 실험에서 문제를 만든 건 거의 항상 뒤쪽이었다.

## 발단 — 리뷰 질문에 적은 답이 반만 맞았다

휙(가칭)은 공유 킥보드 서비스다. 이용자가 킥보드를 세우고 반납 버튼을 누르면 요금이 확정되고, 등록해 둔 카드로 결제가 나간다. Phase 2에서 이 반납 → 결제 흐름을 만든 뒤, 설계 리뷰 질문 하나에 답을 적었다.

> 반납 트랜잭션 안에서 바로 결제(PG 호출)까지 하면 어떤 일이 생기는가? 커넥션 풀 크기 10, PG 응답 30초일 때 동시 반납 20건이면?

내 답은 이랬다. PG 응답이 늦어지면 커넥션 풀이 10개에서 최대치까지 커넥션을 새로 만드느라 부하가 생기고, 최대치에 닿으면 요청이 기다리며 길어진다. 타임아웃이 나면 돈은 빠져나갔는데 우리 쪽 데이터는 없는 상태가 생긴다. 커밋 전까지 락을 쥐니 락 경합이 생기고, 락 순서를 보장하지 않으니 데드락도 날 수 있다.

피드백을 받아 보니 반만 맞았다. 돈은 나갔는데 기록이 없는 상태, 락 경합은 맞았다. 하지만 HikariCP는 설정이 없으면 `minimumIdle`이 `maximumPoolSize`(10)와 같아서 풀이 처음부터 10개로 고정된다. '새로 만드는 부하' 같은 건 없다. 진짜 문제는 그 10개가 PG 응답을 기다리며 아무 일도 하지 않은 채 묶이는 것이었다. 데드락도 과했다. 데드락은 두 트랜잭션이 락을 '서로 반대 순서로' 잡아야 생기고, 트랜잭션이 길면 대기가 길어질 뿐이다. 그리고 제일 중요한 걸 빠뜨렸다. 피해가 반납에서 끝나지 않는다. 커넥션이 필요한 모든 API가 같은 풀 앞에 줄을 선다 ([study-log](../docs/study-log.md) Phase 2 리뷰 1번).

고쳐 적고 넘어갈 수도 있었다. 그런데 '외부 시스템 하나가 느려지면 서비스 전체가 멈춘다'는 말은 아직 머릿속 그림일 뿐이었다. 실제로 얼마나 멈추는지, 그때 지표에는 무엇이 찍히는지, 운영자라면 무엇을 보고 알아챌 수 있는지는 몰랐다. 그래서 직접 터뜨려 보기로 했다. 가짜 PG를 25초 늦게 만들고, 반납 20건을 한꺼번에 밀어 넣고, 그 안을 지표·트레이스·스레드 덤프·프로파일러로 들여다봤다.

이 글은 그 재현 실험(EXP-02)에서 본 것, 그리고 '고친 버전'들이 저마다 다른 방식으로 망가진 과정을 정리한 기록이다. 관측 도구를 고르고 붙인 이야기는 [이전 글](https://velog.io/@dygks684/otel-lgtm-jvm-observability)에 따로 적었다.

## 원래 설계 — 트랜잭션을 나눠 놓긴 했다

사실 결제 서비스는 처음부터 PG 호출을 트랜잭션 밖에 두도록 짜여 있다. 승인 한 번을 여러 구간으로 쪼갠다 ([03-mvp-design](../docs/03-mvp-design.md) 5.3).

```
payForRental(rentalId)
  tx.write { 결제 만들기 }                          → 커밋
  tx.write { 승인 준비: IN_PROGRESS, 요청 키 기록 }  → 커밋
  PG 승인 호출                                      ← 트랜잭션 밖 (응답 대기 최대 30초)
  tx.write { 결과 반영: 승인 / 거절 / 결과 모름 }     → 커밋
```

`tx`는 `TransactionTemplate`을 감싼 `TransactionRunner`다. `@Transactional`은 프록시 기반이라 같은 클래스 안에서 부르면 구간을 나눌 수 없어서 프로그래밍 방식을 골랐다.

함정은 `TransactionTemplate`의 기본 전파가 `REQUIRED`라는 데 있다. 바깥에 이미 트랜잭션이 있으면 새로 시작하지 않고 거기에 합류한다. 그러면 누군가 이런 코드를 쓰는 순간 정성껏 나눈 구간이 전부 바깥 트랜잭션 하나로 녹아 버린다.

```kotlin
// 조건 A: "반납이랑 결제는 한 트랜잭션이어야 안전하지 않나?"
@Transactional
fun returnAndPay(memberId: Long, rentalId: Long, latitude: Double, longitude: Double): RentalResult.Detail {
    val result = returnService.returnDevice(memberId, rentalId, latitude, longitude)
    paymentService.payForRental(rentalId)   // 안쪽 tx.write 구간이 전부 여기에 합류한다
    return result
}
```

결제 코드는 한 줄도 바뀌지 않았다. 바깥에 어노테이션 하나가 붙었을 뿐인데 PG 호출이 트랜잭션 안으로 들어간다. 그래서 이 실험의 조건 A는 '처음부터 잘못 짠 코드'가 아니라 '잘 짠 코드를 한 겹 감싼 코드'로 만들었다.

운영 코드는 반납과 결제를 이벤트로 잇는다. 반납이 커밋된 뒤에만 결제하고, 반납 응답은 PG를 기다리지 않는다.

```kotlin
@Async
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
fun on(event: RentalEnded) {
    paymentService.payForRental(event.rentalId)
}
```

## 여섯 가지 반납 — 무엇을 어떻게 쟀나

반납 입구는 하나로 두고, 기동 설정으로 반납 → 결제를 잇는 방식만 바꿨다.

| 조건 | 반납 → 결제 | 실험 코드 |
|---|---|---|
| A | 바깥 `@Transactional` 하나에 반납 + 결제. 결제 구간(REQUIRED)이 합류해 PG 호출이 트랜잭션 안에 들어간다 | `InTransactionReturn` |
| B | 반납 커밋 → 같은 요청 스레드에서 결제. PG 호출은 트랜잭션 밖 | `SplitTransactionReturn` |
| C | AFTER_COMMIT 리스너가 `@Async` 없이 결제 (운영 코드에서 `@Async`만 뺀 것) | `SyncAfterCommitPaymentListener` |
| C-NS | C + 결제 호출을 `PROPAGATION_NOT_SUPPORTED`로 감쌈 | `SuspendingAfterCommitPaymentListener` |
| D | 운영 코드 그대로 (`@Async` + AFTER_COMMIT) | `RentalPaymentHandler` |
| B-OSIV | B + `spring.jpa.open-in-view=true` | B와 같음 |

C-NS는 처음 계획에 없었다. C를 시험 삼아 돌렸다가 결제가 아예 저장되지 않는 걸 보고(뒤에서 다룬다), '그럼 이렇게 고치면 되지 않나' 싶은 버전을 하나 더 넣은 것이다.

측정 전에 조건별 예상을 적어 뒀다 (EXP-02 가설).

| # | 조건 | 측정 전 예상 |
|---|---|---|
| H1 | A | 반납 10건이 커넥션 10개를 25초씩 쥐고, 반납과 상관없는 주변 조회·위치 보고도 p99 수십 초. Hikari 대기 급증, `idle in transaction` 10개 |
| H2 | B | 반납은 약 25초. 커넥션은 PG를 기다리는 동안 풀에 돌아가 있어 다른 API는 평소와 같다 |
| H3 | C | 처음 예상은 'AFTER_COMMIT이어도 같은 스레드에서 돌면 커넥션을 쥔다'. 시험 실행에서 결제가 저장되지 않아, 공식 측정에서 같은 결과인지와 원인을 확인하기로 고쳐 적었다 |
| H4 | C-NS | 보류된 반납 커넥션을 쥔 채 결제 구간이 커넥션을 하나 더 받는다(추정). A와 비슷하거나 더 나쁠 수 있다 |
| H5 | D | 반납 수십 ms, 다른 API 영향 없음 |
| H6 | B-OSIV | OSIV가 요청 끝까지 커넥션을 쥐므로 트랜잭션을 나눠도 A처럼 고갈된다(추정) |

판단 기준도 먼저 정했다. 반납 구간에 주변 조회·위치 보고 p99가 D 수준에 머무는가(격리), Hikari 대기·획득 시간 초과·`idle in transaction`·스레드 덤프(원인), 그리고 끝난 뒤 결제 상태. 응답은 성공인데 결제가 없는 경우는 느린 것보다 나쁜 결과로 보기로 했다.

| 항목 | 값 |
|---|---|
| 머신 | Ryzen 9 8945HS (8C/16T), RAM 32GB, Windows 11, Docker Desktop(WSL2) |
| 실험 앱 | 리눅스 컨테이너 CPU 2 / 메모리 2GB, JDK 25 (temurin 25.0.5.1), Spring Boot 4.2.0, Spring Framework 7.1.0, Hibernate 7.4.15 |
| 커넥션 풀 | HikariCP 7.1.0, 풀 10개, 획득 대기 30초 (둘 다 기본값) |
| 요청 스레드 | Tomcat 200개 (기본값) |
| DB | PostgreSQL 18 |
| 가짜 PG | WireMock 3.13.2, 승인 지연 25초. Feign 응답 대기는 30초 |
| 서킷 브레이커 | Resilience4j 2.4.0, 운영 설정 그대로 (10초 넘는 느린 호출 80%, 최소 10건, 창 20건) |
| 부하 | k6 1.8.3. 주변 조회 20rps + 위치 보고 20rps(일정 도착률, 150초), 시작 30초 뒤 반납 20건 동시 |
| 관측 | grafana/otel-lgtm 0.42.0 (Prometheus·Tempo·Loki·Pyroscope), Pyroscope 자바 에이전트 2.9.2, 지표 1초 간격, `pg_stat_activity` 1초 스냅숏, 반납 후 5·20·35초 스레드 덤프 |
| 반복 | 조건 6개를 돌아가며 3회씩 + 보충 2회. 표는 3회 중앙값 (최소~최대) |
| 커밋 | `a381b73` (실험 코드는 `f4d20cb`와 같고 그 뒤는 문서만 바뀜) |

질문은 PG 30초였지만 실험은 25초로 잡았다. Feign 응답 대기(30초)보다 짧게 둬서 PG 호출이 시간 초과 없이 끝나게 하고, 30초를 넘기는 경우는 보충 실행으로 따로 돌렸다.

## 결과 — 같은 부하, 같은 결제 코드, 연결 방식만 다르다

먼저 이용자가 겪은 것이다 (k6, 본 부하 150초 전체).

| 조건 | 반납 p50 | 반납 max | 반납 실패 | 주변 조회 p99 | 주변 조회 1초 초과 / 실패 | 위치 보고 p99 |
|---|---|---|---|---|---|---|
| A | 25.0s (25.0~25.1) | 50.6s | 0 | 43.8s (43.8~44.3) | 1,059 / 5 | 44.0s (44.0~44.1) |
| B | 25.1s (25.1~25.2) | 25.2s (25.2~25.3) | 0 | 9.6ms (8.5~12) | 0 / 0 | 29ms (28~33) |
| C | 33ms (23~33) | 92ms (37~119) | 0 | 7.9ms (7.8~11) | 0 / 0 | 21ms (20~21) |
| C-NS | 30.1s (30.0~30.1) | 30.2s (30.0~55.1) | **10** | 28.8s (28.7~28.8) | 637 / 5 | 28.7s (28.7~28.8) |
| D | 23ms (21~28) | 77ms (47~111) | 0 | 8.3ms (7.2~8.5) | 0 / 0 | 22ms (20~28) |
| B-OSIV | 25.1s | 50.2s | 0 | 44.3s (44.2~44.3) | 1,063 / **90** | 44.3s (44.3~44.4) |

주변 조회·위치 보고는 실행마다 각각 약 3,000건이다. 주변 조회 p50은 모든 조건에서 2.8~3.6ms라 중앙값만 봤다면 아무 일도 없었던 것처럼 보인다 ([EXP-02](../docs/experiments/EXP-02-pg-call-in-transaction.md), [summary](../experiments/exp02-pg-in-tx/results/summary.md)).

그리고 서버와 DB 쪽이다.

| 조건 | Hikari active max | 대기(pending) max | 획득 시간 초과 | Tomcat busy max | `idle in transaction` max | 요청 스레드 중 커넥션 대기 (+20초 덤프) |
|---|---|---|---|---|---|---|
| A | 10 | 199 (198~199) | 8 (7~9) | 200 | 10 | 190 / 200 |
| B | 2 (1~10) | 0 (0~12) | 0 | 22 (21~23) | 2 (1~8) | 0 |
| C | 1 (0~1) | 0 | 0 | 2 (0~3) | 3 (2~7) | 0 |
| C-NS | 10 | 209 | 35 (33~38) | 200 | 5 (4~7) | 200 / 200 |
| D | 2 (1~2) | 0 | 0 | 2 (0~2) | 1 (1~2) | 0 |
| B-OSIV | 10 | 199 | 189 | 200 | 6 (5~7) | 190 / 200 |

A·C-NS·B-OSIV가 무너지고 B·C·D는 멀쩡하다. 그런데 멀쩡한 셋 중 C는 결제를 하나도 못 했고, 무너진 셋은 무너진 이유가 서로 다르다. 하나씩 보자.

같은 부하에서 A와 D의 대시보드를 나란히 놓으면 이렇다.

![조건 A 대시보드 개요](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-overview-A.png)

A(반납과 결제를 한 트랜잭션으로)다. 빨간 상자(반납 시각부터 55초)에서 커넥션 대기, 요청 스레드, 응답 시간, PostgreSQL 세션 패널이 한꺼번에 튀고 처리량은 바닥에 붙는다.

![조건 D 대시보드 개요](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-overview-D.png)

D(운영 코드)다. 같은 빨간 상자 안에서 대기는 0, 요청 스레드는 한두 개, 처리량은 20req/s 그대로다. PG(Feign) 패널만 A와 같이 25초짜리 호출을 보여 준다. PG는 똑같이 느렸다는 뜻이다.

## 지도가 안 뜬다 — 주변 조회가 결제랑 무슨 상관인데

A를 운영 장애라고 생각하고, 원인을 모르는 사람이 도구로 따라가 본 순서대로 적는다 ([DIAG-01](../docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)).

처음 눈에 띄는 건 반납이 아니라 주변 조회다.

![조건 A의 uri별 응답 시간](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-http-p99-A.png)

빨간 상자 안에서 반납과 상관없는 주변 조회·위치 보고의 서버 측 max가 30초까지 오른다. 반납(파란 선)은 50.6초다.

지도 첫 화면인 주변 조회는 결제와 아무 관계가 없다. 그런데 같은 순간 같이 느려졌다. 특정 쿼리가 아니라 여럿이 함께 쓰는 자원을 먼저 의심할 이유가 여기서 생긴다. 그래도 순서대로, 느린 주변 조회 트레이스 하나를 열었다.

![느린 주변 조회 트레이스](../docs/assets/captures/phase03/20261206-P13-tempo-exp02-nearby-trace-A.png)

26.3초 걸린 주변 조회다. `connection` 스팬(커넥션을 요청한 때부터 돌려줄 때까지)이 26.3초 내내 이어지고, 실제 쿼리는 1ms도 안 된다.

쿼리는 1ms도 안 걸렸는데 줄은 26초였다. 주변 조회는 느린 게 아니라 커넥션을 못 받았다. 락 대기 패널도 평소와 같았고, 앱 CPU는 2코어 기준 200% 중 5~35%였다 (DIAG-01). 남은 용의자는 커넥션 풀이다.

![조건 A의 Hikari 커넥션](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-hikari-A.png)

반납 20건이 들어온 직후 active는 10/10에 붙고, 커넥션을 기다리는 요청(pending)이 0에서 199까지 올라 50초 넘게 200 가까이 머문다.

![뭔가 잘못되어 가고 있는 거 같지? 크게 잘못되어 가고 있어](../blog-assets/memes/picked/Y711.png)

예상은 대기 10~30 정도였다. 동시 반납 20건에 배경 요청 몇 개가 줄을 서는 그림을 생각했다. 199에서 멈춘 이유는 풀이 아니라 Tomcat 요청 스레드 200개가 상한이기 때문이다. 기다리는 요청이 스레드를 하나씩 다 차지했고, 스레드가 바닥나자 대기 수도 더 늘 수 없었다. Tomcat busy도 반납 직후 200/200이다.

스레드 덤프를 보면 더 분명하다. 반납 후 20초에 `jcmd`로 찍은 덤프다 ([근거](../experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt)).

```
## 스레드 덤프 반납 +20초 (jcmd Thread.print, 요청 스레드 200개)
- PG 응답 대기 (Feign 소켓 읽기): 10
- 커넥션 대기: 190

"http-nio-8080-exec-3" #56 [61] daemon prio=5 os_prio=0
   java.lang.Thread.State: TIMED_WAITING (parking)
	at com.zaxxer.hikari.util.ConcurrentBag.borrow(ConcurrentBag.java:192)      ← 여기
	at com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:160)
	at com.zaxxer.hikari.pool.HikariPool.getConnection(HikariPool.java:142)
	at com.zaxxer.hikari.HikariDataSource.getConnection(HikariDataSource.java:127)
	at org.springframework.transaction.support.AbstractPlatformTransactionManager.startTransaction(AbstractPlatformTransactionManager.java:532)
	...
	at com.whik.experiment.pgintx.InTransactionReturn$$SpringCGLIB$$0.returnAndPay(<generated>)
```

요청 스레드 200개 중 190개가 `ConcurrentBag.borrow`에 있다. HikariCP가 커넥션을 빌려주는 곳으로, 스레드 로컬 목록과 공유 목록을 훑은 뒤 빈 게 없으면 핸드오프 큐에서 `connectionTimeout`만큼 기다린다 ([ConcurrentBag.java](https://github.com/brettwooldridge/HikariCP/blob/a4d93f4f85517f90e632b795486d7102e933d7ff/src/main/java/com/zaxxer/hikari/util/ConcurrentBag.java#L161-L203)). 나머지 10개의 스택은 `NioSocketImpl.timedRead` ← `feign.SynchronousMethodHandler` ← `PaymentService.payForRental` ← `InTransactionReturn.returnAndPay` ← `TransactionInterceptor`로 이어진다. PG 응답을 `@Transactional` 안에서 기다리는 10개가 커넥션 10개를 다 쥐고 있다.

그 10개가 DB에서는 어떻게 보이는지 `pg_stat_activity`를 봤다.

![조건 A의 PostgreSQL 세션 상태](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-pg-activity-A.png)

빨간 선이 `idle in transaction`이다. 10개가 약 25초씩 두 번, 띠처럼 깔려 있다.

```
| pid   | state               | 트랜잭션 나이(초) | wait_event        | query(앞 70자)                     |
| 21251 | idle in transaction | 10.225          | Client/ClientRead | insert into pg_transactions (amount,idempotency_key,order_id,payment_i |  ← 앱이 다음 말을 안 한다
| 21252 | idle in transaction | 10.229          | Client/ClientRead | insert into pg_transactions (amount,idempotency_key,order_id,payment_i |
  ... (10개 모두 같음, 반납 후 약 11초 스냅숏)
```

마지막 쿼리는 PG 요청 기록 INSERT, 대기 이벤트는 `ClientRead`다. DB는 일하고 있지 않다. 트랜잭션을 연 채로 앱이 무언가를 기다리고 있고, DB는 그 앱이 다음 쿼리를 보내 주기만 기다린다.

![This is fine](../blog-assets/memes/picked/M277.jpg)

DB 입장에서는 평화로운 오후다. 세션은 전부 쉬고 있고 락 대기도 없다. 불은 앱에서 났다.

이 인과를 한 장으로 묶어 주는 건 느린 반납의 트레이스다.

![50.6초 걸린 반납 트레이스](../docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-A.png)

2차로 들어온 반납이다. 위쪽 빨간 상자가 앞 반납 10건이 커넥션을 놓기를 기다린 25.4초, 아래쪽 상자가 커넥션을 쥔 채 기다린 PG 승인 25초다. Feign의 `HTTP POST` 스팬이 `connection` 스팬 안에 들어 있다.

시간이 전체적으로 어디에 쓰였는지는 Pyroscope의 wall 프로파일로 봤다. 반납 후 60초 동안 모든 스레드의 벽시계 시간을 더한 것이다.

![조건 A의 wall 프로파일](../docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-wall-A.png)

커넥션 대기(`ConcurrentBag.borrow`) 2.63시간, PG 호출(`SynchronousMethodHandler.invoke`) 7.70분이다. 전체 wall은 4.03시간이다.

![조건 D의 wall 프로파일](../docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-wall-D.png)

같은 부하의 D다. PG 호출 시간은 비슷한데(6.85분) 커넥션 대기는 목록에 아예 없다.

PG를 기다린 시간은 7.7분인데, PG를 기다리는 요청을 기다린 시간이 2.63시간이다. 서비스를 멈춘 건 느린 PG 자체가 아니라 그 PG를 커넥션을 쥔 채 기다린 10개의 요청이었다.

### 시간 초과는 왜 8건뿐인가

풀이 이렇게 막혔는데 커넥션 획득 시간 초과는 3회 중앙값 8건(7~9)뿐이었다. 로그는 이런 모양이다.

![Hikari 획득 시간 초과 로그](../docs/assets/captures/phase03/20261206-P13-loki-exp02-hikari-timeout-A.png)

`Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=198)`. 커넥션 10개가 모두 일하는 중이고 198개가 기다린다. 로그에 붙은 trace_id로 실패한 요청의 트레이스까지 바로 넘어간다.

PG 지연(25초)이 획득 대기 상한(30초)보다 짧아서다. 앞 반납이 25초 만에 커넥션을 놓으니 기다리던 요청 대부분이 30초가 되기 전에 커넥션을 받는다. 오래 기다리긴 했어도 대부분은 실패까지 가지 않은 것이다.

그러면 PG가 30초를 넘기면 어떻게 될까. 지연을 35초로 올려 한 번 더 돌렸다 (보충, 1회). 1차 반납 10건은 Feign이 30초에 시간 초과로 끊어 결과 모름(UNKNOWN)으로 커밋하고 30.2초에 200을 돌려줬다. 그 30초 동안 커넥션을 쥐고 있었으니 2차 반납 10건은 커넥션 획득 대기 30초를 넘겨 반납 자체가 500으로 실패했다. 대여 10건이 진행 중(ACTIVE)으로 남았다. 이용자는 킥보드를 세웠는데 요금은 계속 오른다. 결과 모름 결제는 대사 배치가 가짜 PG 주문 조회(항상 404)를 보고 FAILED로 정리했는데, 이건 가짜 PG라서 나온 결과다. 실제 PG였다면 승인된 주문을 찾았을 것이다 (EXP-02 보충 실행).

## 그냥 풀을 키우면 안 되나

이쯤에서 나올 반론이다. 풀이 10개라 막혔으면 50개, 100개로 늘리면 되지 않나.

계산부터 해 보면 답이 보인다. 반납 한 건이 커넥션을 25초 쥔다면, 풀 10개로 처리할 수 있는 반납은 25초에 10건, 초당 0.4건이 상한이다. 풀을 20개로 늘리면 0.8건이 된다. 상한이 오를 뿐 구조는 그대로다. 동시 반납이 풀 크기를 넘는 순간 똑같이 모든 커넥션이 PG를 기다리고, 주변 조회는 다시 그 뒤에 줄을 선다. 반납은 출퇴근 시간처럼 한꺼번에 몰리기 쉽고, PG가 느려지는 날은 예고 없이 온다. 풀을 늘리는 건 줄을 뒤로 미룰 뿐이다. 이건 계산이고 풀 크기를 바꿔 재지는 않았다.

DB 쪽 비용도 있다. 커넥션 하나는 PostgreSQL에서 프로세스 하나다. HikariCP 위키의 [About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing)은 풀 크기의 출발점을 `(코어 수 × 2) + 유효 스핀들 수` 정도로 잡고, 풀은 생각보다 작아야 한다고 말한다. 일을 하는 커넥션 기준이다. 이번 실험에서 커넥션 10개는 일을 하지 않았다. 아무것도 안 하는 커넥션을 위해 풀을 키우는 건 DB에 일 없는 손님 자리를 늘리는 셈이다.

DIAG-01에서도 같은 결론을 적었다. 풀 확장은 동시 반납 수가 풀보다 크면 같은 일이 반복되는 임시 조치이고, 근본 해결은 PG를 기다리는 동안 커넥션을 쥐지 않는 것이다.

## B와 D — 재미없을 만큼 멀쩡하다

B는 결제 코드를 그대로 두고 바깥 `@Transactional`만 뺀 것이다. 반납 응답은 PG만큼 늦지만(25.1초), 커넥션은 PG를 기다리는 동안 풀에 돌아가 있다. 대기 0, active 중앙값 2, 주변 조회 p99 9.6ms. 3회 중 1회만 대기가 12까지 올랐는데, 반납 20건이 동시에 첫 DB 구간에 들어간 1초짜리 순간이었고 PG를 기다리는 동안은 0이었다.

B에도 남는 게 하나 있다. 반납 20건이 요청 스레드 20개를 25초씩 쥔다(Tomcat busy 최대 22). 커넥션 풀에서 생기던 문제가 동시 반납이 요청 스레드 수(200)에 가까워지면 이번엔 스레드 풀에서 생길 것이다. 이 실험에서는 재지 않았다.

D는 반납이 23ms에 끝난다. 결제는 `@Async` 실행기로 넘어가고 요청 스레드는 바로 풀린다.

![조건 D의 uri별 응답 시간](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-http-p99-D.png)

같은 빨간 상자인데 세로축 단위가 초가 아니라 ms다. 주변 조회의 서버 max는 19ms다.

B와 D는 이 글에서 가장 지루한 결과다. 지루하라고 만든 코드니 다행이다. 문제는 이 둘 사이, '반납 응답은 빨리 주고 싶은데 `@Async`는 좀 부담스럽다'에서 나올 법한 버전들이었다.

## 반전 1 — 커밋 뒤로 뺐더니 결제가 사라졌다

C는 운영 코드에서 `@Async` 하나만 뺀 것이다. 반납이 커밋된 뒤에 결제하니 PG 호출은 반납 트랜잭션 밖이다. 결과만 보면 D만큼 빠르다. 반납 33ms, 주변 조회 p99 7.9ms, 대기 0.

그런데 끝난 뒤 DB를 열어 보니 이랬다 ([근거](../experiments/exp02-pg-in-tx/results/evidence/C-payment-lost.txt)).

```
# 결제 상태
   status    | count
-------------+-------
 APPROVED    |     2
 IN_PROGRESS |     1

# 대여 상태
 status | count
--------+-------
 ENDED  |    20     ← 반납은 됐는데 결제가 안 된 대여
 PAID   |     2
```

반납 20건 모두 200을 받았다. 그런데 결제는 3건뿐이고, 그 3건마저 반납 경로가 아니라 1분 뒤 도는 누락 결제 스캔이 만든 것이었다 (스캔 트레이스에서 PG 호출 25초가 차례로 세 번 나간다). 3회 모두 똑같았다. 응답은 성공, 지표는 정상, 결제는 없음. 알림이 울릴 일이 없는 장애다.

![이의 있소!](../blog-assets/memes/picked/Y730.png)

'AFTER_COMMIT이면 커밋 뒤에 도니까 안전하다'에 이의를 걸어야 했다. 커밋이 끝났다고 트랜잭션이 다 치워진 건 아니었다.

Spring Framework 7.1.0과 Hibernate 7.4.15 소스, 그리고 이 실험의 트레이스·로그로 따라간 순서는 이렇다 (EXP-02 "C: 결제가 조용히 사라지는 이유").

```
ReturnService.returnDevice() 커밋
  AbstractPlatformTransactionManager.processCommit
    doCommit                      DB 커밋 끝
    triggerAfterCommit
    triggerAfterCompletion        ← AFTER_COMMIT 리스너가 여기서 돈다
      리스너 → payForRental
        TransactionTemplate(REQUIRED): EntityManager가 아직 스레드에 묶여 있고
                                       isTransactionActive()도 true → "진행 중"으로 보고 합류
        persist(Payment)           트랜잭션이 진행 중이 아니라 IDENTITY INSERT를 미룸, id = 0
        구간 "커밋"                합류한 것이라 아무것도 커밋하지 않음
        findById(0)                없음 → PAYMENT_NOT_FOUND
      예외 → 로그만 남기고 삼킴
    cleanupAfterCompletion        EntityManager·커넥션 정리 (미뤄진 INSERT는 버려짐)
반납 응답 200
```

리스너가 도는 시점에 반납 트랜잭션의 EntityManager는 아직 스레드에 붙어 있다. 정리는 리스너가 끝난 다음이다. 그래서 결제 서비스의 `TransactionTemplate`은 새 트랜잭션을 열지 않고 이미 끝난 트랜잭션에 합류한다. Hibernate는 트랜잭션이 진행 중이 아니면 IDENTITY 키 엔티티의 INSERT를 미루기 때문에, 결제 엔티티는 id가 0인 채로 돌아오고 다음 구간에서 그 결제를 찾지 못한다.

트레이스의 SQL 스팬이 이걸 그대로 보여 준다.

```
query  start=0.010s  sql: update rentals set end_latitude=?, ...      반납
query  start=0.010s  sql: update devices set battery_level=?, ...     반납
                                                                       (commit 0.017s)
query  start=0.018s  sql: select ... from payments p1_0 where ...     결제: 대여 ID로 조회
query  start=0.019s  sql: select ... from payments p1_0 where ...     결제: id로 조회 → 없음
                                                                       ← insert into payments가 없다
```

예외는 `TransactionSynchronizationUtils`가 `TransactionSynchronization.afterCompletion threw exception`으로 로그만 남기고 삼킨다. Loki에 반납 20건마다 한 줄씩, `PAYMENT_NOT_FOUND` 20줄이 있었다. 문서에도 "logged but not propagated"라고 적혀 있다.

Spring은 경고를 해 두긴 했다. `@TransactionalEventListener` 문서에 이런 문장이 있다.

> the transaction will have been committed or rolled back already, but the transactional resources might still be active and accessible. As a consequence, any data access code triggered at this point will still "participate" in the original transaction, but changes will not be committed

읽을 때는 '그렇구나' 하고 넘긴 문장이었다. 실제로 겪으니 'changes will not be committed'가 '결제가 사라진다'는 뜻이었다.

안전망은 있다. 누락 결제 스캔이 결국 메운다. 하지만 한 건에 25초씩 차례로 처리하니 반납 20건이면 20 × 25초, 10분 가까이 걸린다(계산값). `@Async` 하나를 빼는 리팩터링이 테스트 없이 들어가면 이런 일이 생긴다. 응답이 느린 것보다 훨씬 나쁘다.

## 반전 2 — 고치려고 바꾼 전파 옵션이 교착을 만들었다

C의 원인이 '끝난 트랜잭션에 합류'라면, 합류하지 못하게 떼어 내면 된다. 리스너에서 결제 호출을 `PROPAGATION_NOT_SUPPORTED`로 감싸면 끝난 반납 트랜잭션이 보류(suspend)되고, 결제 서비스의 구간들이 각자 새 트랜잭션을 연다. Spring 문서(`TransactionSynchronization.afterCommit`)는 여기서 `REQUIRES_NEW`를 권하지만, 결제 호출 전체를 `REQUIRES_NEW`로 감싸면 PG 호출이 새 트랜잭션 안에 들어가 A로 돌아간다. 구간 트랜잭션을 살리려고 NOT_SUPPORTED를 골랐다.

```kotlin
private val notSupported = TransactionTemplate(transactionManager).apply {
    propagationBehavior = TransactionDefinition.PROPAGATION_NOT_SUPPORTED
}

@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
fun on(event: RentalEnded) {
    notSupported.executeWithoutResult { paymentService.payForRental(event.rentalId) }
}
```

결과는 A보다 나빴다. 반납은 p50 30.1초가 걸렸고 20건 중 10건은 500으로 실패했다. 대여 10건이 진행 중으로 남았다. 획득 시간 초과는 35건(33~38)으로 A(8건)보다 훨씬 많다. 그리고 30초 시간 초과로 풀릴 때까지 PG 호출은 한 건도 나가지 않았다. 고친 버전이 원래 버전보다 반납을 더 많이 실패시켰다.

스레드 덤프에 답이 있었다 ([근거](../experiments/exp02-pg-in-tx/results/evidence/C-NS-20261206-160951-C-NS.txt)).

```
## 스레드 덤프 반납 +20초 (요청 스레드 200개)
- 커넥션 대기 (보류된 커넥션을 쥔 채): 10
- 커넥션 대기: 190

"http-nio-8080-exec-1" #53 [57] daemon prio=5 os_prio=0
   java.lang.Thread.State: TIMED_WAITING (parking)
	at com.zaxxer.hikari.util.ConcurrentBag.borrow(ConcurrentBag.java:192)                 ← 두 번째 커넥션을 기다린다
	...
	at com.whik.support.tx.TransactionRunner.write(TransactionRunner.kt:21)
	at com.whik.application.payment.PaymentService.payForRental(PaymentService.kt:46)
	at com.whik.experiment.pgintx.SuspendingAfterCommitPaymentListener.on(SuspendingAfterCommitPaymentListener.kt:40)
	...
	at org.springframework.transaction.support.AbstractPlatformTransactionManager.processCommit(AbstractPlatformTransactionManager.java:838)
	at com.whik.application.rental.ReturnService$$SpringCGLIB$$0.returnDevice(<generated>)   ← 첫 번째 커넥션은 아직 여기 있다
```

같은 스택 안에 두 가지가 같이 있다. 아래쪽은 아직 정리되지 않은 반납 트랜잭션(커넥션 하나를 쥐고 있다)이고, 위쪽은 결제 구간이 새 커넥션을 달라고 기다리는 중이다.

보류는 커넥션을 풀에 돌려주지 않는다. `JpaTransactionManager.doSuspend`는 EntityManager와 커넥션 홀더를 스레드에서 떼어 옆에 보관할 뿐이다. 게다가 Spring은 Hibernate에 `hibernate.connection.handling_mode=DELAYED_ACQUISITION_AND_HOLD`를 넣는다(`HibernateJpaVendorAdapter`). 커넥션은 트랜잭션이 끝날 때가 아니라 EntityManager가 닫힐 때 풀로 돌아가고, 반납 트랜잭션의 EntityManager는 리스너가 끝난 뒤에야 닫힌다.

그래서 리스너가 도는 동안 반납 한 건이 커넥션을 두 개 쓴다. 보류된 반납 커넥션 하나, 결제 구간이 새로 받는 커넥션 하나. 반납 10건이 첫 커넥션 10개를 다 잡은 채 리스너에 들어가면 풀에 남은 게 없다. 10개 모두 하나를 쥐고 하나를 더 기다리며, 누구도 놓지 않는다. 30초 획득 시간 초과가 유일한 탈출구다. 로그와 응답 수로 보면, 먼저 들어간 10건은 결제 구간이 커넥션을 못 받고 실패했지만, 이 예외도 C처럼 afterCompletion에서 삼켜져 반납은 200으로 끝났다(Loki에 `Could not open JPA EntityManager for transaction` 10줄). 나머지 10건은 반납 트랜잭션에 쓸 커넥션부터 못 받아 500이 됐다.

![C-NS 반납 트레이스](../docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-C-NS.png)

위쪽 빨간 상자의 첫 `connection` 스팬은 반납 커밋(약 12ms) 뒤에도 30초 동안 열려 있다. 아래쪽 상자가 결제 구간의 두 번째 `connection`으로, 30초를 기다리다 오류로 끝난다.

교착인데 DB는 모른다. PostgreSQL의 데드락 감지(`deadlock_timeout` 기본 1초)는 DB 안의 락 순환만 본다. 이 교착은 앱 안의 풀에서 생겼다. 보류된 커넥션은 커밋이 끝났으니 DB에서는 그냥 `idle`이다.

![C-NS의 PostgreSQL 세션 상태](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-pg-activity-C-NS.png)

A와 같은 패널인데 `idle in transaction` 띠가 없다. 교착이 풀린 직후 잠깐 5개까지 올랐을 뿐이고, 가장 긴 트랜잭션은 0.1초다.

A에서는 `idle in transaction` 알림이 원인을 가장 직접 가리켰다. C-NS에서는 그 알림이 아무것도 잡지 못한다. DB 지표만 보면 이상이 없고, Hikari 지표·스레드 덤프·트레이스의 `connection` 스팬 길이로만 보인다. (C-NS의 대기가 200을 넘어 209인 건 요청 스레드 말고 `task-*` 스레드도 같이 기다렸기 때문으로 보인다. Loki 시간 초과 로그에 `task-4`, `task-6`이 있는데 따로 세지는 않았다.)

이 모양에는 선례가 있다. 우아한형제들 기술블로그의 [HikariCP Dead lock 글](https://techblog.woowahan.com/2664/)이 같은 모양이다. 거기서는 외부 API가 아니라 `hibernate_sequence` 채번 때문에 작업 하나가 커넥션을 두 개 썼다. 원인은 달라도 하나를 쥔 채 하나를 더 기다리는 스레드가 풀 크기만큼 모이면 끝이라는 점은 같다. HikariCP 위키도 이 경우의 최소 풀 크기를 `Tn × (Cm − 1) + 1`(Tn: 최대 스레드 수, Cm: 스레드 하나가 동시에 쥐는 최대 커넥션 수)로 적어 둔다. 이 실험의 반납 20건에 대입하면 20 × (2 − 1) + 1 = 21이다. 계산일 뿐이고, 동시 반납이 늘면 이 숫자도 따라 늘어야 하니 해결책이라기보다는 '이 구조가 얼마나 빨리 막히는가'를 보여 주는 숫자다.

Spring이 권하는 `REQUIRES_NEW`도 같은 이유로 커넥션을 두 개 쓴다(보류 + 새 트랜잭션). 리스너에서 동기로 DB 작업을 하는 한 '커밋 뒤에도 커넥션 하나를 더 쥔다'는 건 피할 수 없다고 본다. 다만 REQUIRES_NEW는 재지 않았다(추정).

## 반전 3 — 트랜잭션은 나눴는데 커넥션은 안 나눠졌다

B-OSIV는 B와 코드가 같고 `spring.jpa.open-in-view=true`만 다르다. 트랜잭션은 제대로 나뉘어 있고 PG 호출도 트랜잭션 밖이다. 그런데 결과는 A와 거의 같았다. 주변 조회 p99 44.3초, 대기 199, 요청 스레드 190개가 커넥션 대기.

![B-OSIV 반납 트레이스](../docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-B-OSIV.png)

`connection` 스팬 하나가 25.05초짜리 요청 전체를 덮는다. 반납 커밋(19ms)과 결제 구간 커밋(28·35ms)이 다 끝났는데도 커넥션은 열려 있고, 아래쪽 상자의 PG 승인 25초가 그 안에 있다.

OSIV(`OpenEntityManagerInViewInterceptor`)는 요청이 시작될 때 EntityManager를 스레드에 묶고 요청이 끝날 때 닫는다. 여기에 반전 2의 `DELAYED_ACQUISITION_AND_HOLD`가 겹친다. 커넥션은 EntityManager가 닫힐 때 돌아가므로, 처음 받은 커넥션을 요청이 끝날 때까지 쥔다. 트랜잭션은 구간마다 끝나지만 커넥션은 하나를 계속 쓴다. 트랜잭션 경계를 아무리 잘 그려도 커넥션 경계는 따로 놀 수 있다는 걸 가장 분명하게 보여 준 조건이다.

DB에서는 역시 `idle`로 보인다(`idle in transaction` 최대 6). Spring Boot는 `spring.jpa.open-in-view`를 따로 설정하지 않으면 켜 두고 기동할 때 경고를 남긴다. 이 저장소는 `false`로 둔다.

예상과 다른 점이 하나 있었다. 획득 시간 초과가 A보다 훨씬 많다.

![B-OSIV 획득 시간 초과 누적](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-timeouts-B-OSIV.png)

B-OSIV의 시간 초과 누적은 189건이다. 같은 2회차의 A는 9건이었다. 주변 조회·위치 보고 실패도 각각 90건이다.

트레이스에서 차이 하나는 찾았다. 2차 반납 10건이 커넥션을 받는 시각이 다르다. B-OSIV에서는 1차 반납이 커넥션을 놓은 직후(반납 후 25.10~25.12초) 2차 10건이 한꺼번에 받아 다시 25초를 쥐었고, 그동안 기다리던 배경 요청이 30초를 넘겨 실패했다. A에서는 2차 반납 절반이 25.04초, 나머지가 약 25.5초에 받아서, 그 사이 0.5초 동안 배경 요청이 커넥션을 돌려 썼다. 왜 A에서만 2차 반납의 획득이 둘로 나뉘는지는 확인하지 못했다. HikariCP 핸드오프 순서와 관련이 있어 보이지만 미검증이다.

## D의 청구서 — 실행기 8개와 늦게 열리는 서킷

D가 정답이라고 하고 끝내면 반쪽이다. 반납 응답에서 사라진 25초는 없어진 게 아니라 다른 데로 옮겨 갔다.

결제는 `applicationTaskExecutor`에서 돈다. Spring Boot 기본값은 코어 8, 대기열 무제한이다. 반납 20건이면 8건씩 25초 단위로 나간다.

![D의 @Async 실행기](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-async-executor-D.png)

active가 8에서 더 오르지 않고, 대기열(노란 선)이 25초마다 계단처럼 줄어든다. 대기열 수에는 결제 말고 다른 `@Async` 이벤트도 섞여 있다.

![D의 Tempo 검색](../docs/assets/captures/phase03/20261206-P13-tempo-exp02-search-D.png)

반납은 수십 ms짜리 트레이스로 끝나고, 결제 PG 호출(`HTTP POST`, 25초)은 반납과 다른 트레이스로 8건씩 묶여 나간다.

PG 호출 시작은 반납 후 0초에 8건, 25~26초에 8건, 50~51초에 2~3건이었고, 마지막 묶음은 반납 후 약 75초에 끝났다. 그 사이 서킷 브레이커가 끼어든다. 두 번째 묶음 8건이 느린 호출로 기록된 시점(반납 후 51~52초, 누적 16건)에 서킷이 열렸고, 그 뒤에 시작한 결제 2~4건은 PG에 가지 못하고 `NOT_SENT`로 남았다. 운영에서는 대사와 누락 스캔이 나중에 메울 것이다. 이번 실행 시간 안에서는 확인하지 않았다.

서킷 브레이커가 A를 구해 줄 수 있었을까. A에서도 서킷은 반납 후 52초에 열렸지만 결제는 모두(워밍업 2건 포함 22건) 승인됐다. 반납 20건이 거의 동시에 PG를 불러 모든 호출이 서킷이 열리기 전에 통과했기 때문이다. 서킷을 끄고(`CB=off`) 돌린 A도 주변 조회 p99 43.8초로 같았다. 느린 호출이라고 판단하려면 그 호출이 끝나야 하고, 그때는 이미 풀이 25초 동안 막혀 있었다. 서킷은 다음 호출을 막아 줄 뿐 이미 쥔 커넥션을 돌려주지는 못한다.

하나 더 있다. D에서는 결제의 SQL·Feign 스팬이 반납 트레이스에 붙지 않고 각각 부모 없는 트레이스로 남는다. `@Async` 실행기에 관측 컨텍스트가 전파되지 않아서다. 반납 하나를 따라가다 결제에서 길을 잃는다. `ContextPropagatingTaskDecorator` 같은 것으로 풀 수 있을 것으로 보지만 미검증이다.

## 곁가지 — 서버는 30초라는데 k6는 45초라고 한다

A에서 k6가 본 주변 조회 최대 지연은 45.5초인데, 서버 지표(`http.server.requests` max)는 30.0초다. 서버 쪽 시간은 획득 대기 상한(30초)에 묶이니 30초가 맞다. 그럼 나머지 15초는 어디서 썼을까.

A 2회차에서 주변 조회·위치 보고 중 691건이 서버가 낼 수 있는 최대(30.2초)보다 오래 걸렸고, 모두 반납 후 4~22초, 즉 Tomcat busy가 200이던 동안 시작했다. 반납 전과 D에서는 이런 요청이 없다. 그래서 차이를 Tomcat 작업 큐에서 기다린 시간으로 본다. Spring Boot 4.2 기본값은 `threads.max` 200, `max-connections` 8192, `threads.max-queue-capacity`가 `Integer.MAX_VALUE`다. 연결은 받아 주지만 요청 스레드가 다 막혀 있으면 요청은 큐에서 스레드를 기다리고, `http.server.requests` 타이머는 요청 스레드가 필터를 시작할 때부터 재므로 그 대기는 들어가지 않는다. 큐 길이는 지표로 나오지 않아 직접 재지 못했다(추정). 확실한 건 하나다. 서버 지표만 보면 이번처럼 최악 지연을 15초 넘게 낮춰 보게 된다.

스레드 덤프에서도 비슷한 일이 있었다. 처음에는 `/actuator/threaddump`로 덤프를 떴는데, 시험 실행에서 반납 후 +20초에 요청한 덤프가 51.8초에 찍혔다. 관리 엔드포인트도 같은 Tomcat 요청 스레드에서 돌기 때문이다. 진단 도구가 환자와 같은 줄에 서 있었다. `docker exec ... jcmd 1 Thread.print -l`로 JVM에 직접 붙도록 바꾸자 요청부터 완료까지 0.6~0.8초였다. 운영이라면 `management.server.port`로 관리 포트를 따로 두거나 `jcmd`를 쓸 수 있게 해 둬야 장애 중에도 덤프를 뜰 수 있다.

## 삽질 고백 — 가짜 PG가 먼저 장애를 냈다

여기서 방법론 관련 삽질 몇 개를 고백해야 한다.

첫 시험 실행(A)에서 반납이 평균 59ms에 끝났다. PG 호출이 트랜잭션 안에 있으면 막힌다는 걸 보여 주려는 실험인데 아무것도 막히지 않았다. 끝난 뒤 결제는 FAILED 12, UNKNOWN 3, READY 7로 엉망이었다. 원인은 가짜 PG 응답 템플릿 끝의 `{{jsonPath request.body '$.amount'}}}`였다. JSON을 닫는 `}`가 Handlebars의 `}}`에 붙어 `}}}`가 됐고, Handlebars는 이걸 세 겹 괄호로 읽어 템플릿 오류를 냈다. WireMock은 바로 500을 돌려줬고, 앱은 결과 모름 → 대사 → 거절 정리 → 서킷 열림 순서로 성실하게 반응했다. 반납이 빨랐던 건 PG가 기다리지 않고 바로 실패했기 때문이다. 괄호 앞에 공백 하나(`}} }`)를 넣고 curl로 25초 지연을 확인한 뒤 다시 돌렸다. 덕분에 PG 5xx가 대사와 서킷까지 이어지는 경로는 덤으로 확인했다.

두 번째는 히스토그램이다. 50초 걸린 반납이 대시보드에서 p99 30초로 보였다. Micrometer 히스토그램의 기본 최대 기대값이 30초라 그보다 큰 값은 상한 근처로 잘린다. 실험 설정에서 `http.server.requests`를 120초 등으로 올리자 반납 p99가 약 51초로 나왔다. 30초 넘는 현상을 재는데 30초에서 잘리는 자를 쓰고 있었던 셈이다.

세 번째는 부하 생성기다. 시험 실행 A에서 k6 `dropped_iterations`가 약 850이었다. 응답이 수십 초씩 막히면 일정 도착률을 지키는 데 VU가 훨씬 많이 필요한데, `preAllocatedVUs` 50에서 도중에 VU를 만들며 따라가지 못했다. 조건마다 실제로 보낸 부하가 달라지는 셈이라 비교가 무의미해진다. 1,000으로 올리고 나서 공식 측정 20회 모두 0이었고 VU는 최대 약 1,810개까지 썼다. 비슷한 실험을 하실 분은 결과 표보다 `dropped_iterations`를 먼저 보시기를.

## 가설 판정

| # | 가설 | 판정 | 비고 |
|---|---|---|---|
| H1 | A는 풀을 고갈시키고 상관없는 API까지 멈춘다 | 확인 | 대기는 10~30이 아니라 199. 상한은 풀이 아니라 요청 스레드 200개. 시간 초과는 PG 지연(25초)이 획득 대기(30초)보다 짧아 8건뿐 |
| H2 | B는 반납만 느리고 다른 API는 멀쩡하다 | 확인 | 요청 스레드를 반납 수만큼 25초씩 쥐는 건 남는다 (스레드 풀 포화는 재지 않음) |
| H3 | C는 같은 스레드에서 커넥션을 쥔다 | 기각 (다른 실패) | 커넥션 점유가 아니라 결제 유실. 끝난 트랜잭션에 합류해 INSERT가 버려지고 예외는 삼켜진다 |
| H4 | C-NS는 커넥션을 두 개 써서 A만큼 나쁠 수 있다 | 확인, 예상보다 나쁨 | 커넥션 풀 교착. 반납 10건 실패, PG 호출은 시간 초과 전까지 0건. DB 지표에는 안 보인다 |
| H5 | D는 반납도 다른 API도 영향이 없다 | 확인 (조건부) | 결제는 실행기 8개로 마지막이 약 75초, 서킷이 열린 뒤 2~4건 `NOT_SENT` |
| H6 | B-OSIV는 트랜잭션을 나눠도 A처럼 고갈된다 | 확인 | 시간 초과가 A보다 훨씬 많은 이유(189 vs 8)는 미검증 |

## 정리 — 남기는 것과 지켜볼 것

운영 코드(D)를 유지한다. 다만 이번 실험으로 D를 고른 이유가 바뀌었다. 처음 이유는 'PG 호출이 트랜잭션 밖에 있으니까'였다. 실험해 보니 그 조건을 만족하는 C, C-NS, B-OSIV가 각각 결제 유실, 풀 교착, 풀 고갈로 망가졌다. 지금 이유는 '반납 요청이 끝날 때 커넥션도 요청 스레드도 확실히 놓기 때문'이다.

그래서 코드에 남길 것은 이렇다. `@Async` 없는 AFTER_COMMIT 리스너에서 DB를 쓰는 코드는 테스트나 규칙으로 막는다. C는 응답도 지표도 정상이라 운영에서는 발견이 늦다. OSIV는 지금처럼 꺼 둔다. 그리고 D가 떠넘긴 숙제, 실행기 크기와 대기열 상한, 서킷이 열린 뒤 `NOT_SENT` 결제가 메워지는 시간은 따로 잰다.

관측에서 지켜볼 것은 DIAG-01에 알림 후보로 적었다. 기준값은 아직 가정이다.

| 알림 후보 | 이번 실험에서 |
|---|---|
| `hikaricp_connections_pending > 0`이 30초 지속 | A는 반납 후 2초 만에 199 |
| PostgreSQL `idle in transaction` 트랜잭션 나이 > 5초 | A의 원인을 가장 직접 가리킨다. C-NS·B-OSIV는 `idle`이라 못 잡는다 |
| PG 클라이언트 지연 p99 > 5초 | 원인 쪽(외부)이 먼저 보인다 |

`idle in transaction` 알림 하나로 충분하지 않다는 게 이번에 배운 것 중 제일 비싼 것이다. 풀 대기 지표는 세 조건 모두에서 200 가까이 올랐다.

아직 재지 않은 후보도 적어 둔다. HikariCP `leakDetectionThreshold`(기본 0, 꺼짐)를 켜면 커넥션을 오래 쥔 스레드의 스택이 로그로 남아 스레드 덤프 없이 원인을 볼 수 있을 것이다. 관리 포트 분리, `@Async` 실행기 컨텍스트 전파도 있다. 외부 호출이 있는 기능과 조회 API의 풀을 나누는 벌크헤드도 후보지만, 문제가 확인된 뒤에 비교할 일이다. 모두 미검증이다.

![It's not the DB / There's no way it's the DB / It was the connection pool](../blog-assets/memes/picked/haiku-pool.png)

설계 리뷰 답안에 '커넥션을 새로 만드는 부하'라고 적었던 걸 생각하면, 풀은 처음부터 10개였고 끝까지 10개였다. 늘어난 건 커넥션이 아니라 그 앞의 줄이었다.

## 한계

- 가짜 PG(WireMock)의 고정 지연 25초다. 실제 PG 장애는 지연이 고르지 않고 연결 거부·5xx가 섞인다. PG 35초 보충 실행의 FAILED 10건은 가짜 PG의 주문 조회가 항상 404라서 나온 결과다.
- 한 호스트(Windows + Docker Desktop WSL2)에서 앱·DB·부하 생성기·관측 백엔드가 같이 돈다. 앱은 CPU 2 / 메모리 2GB로 묶었다. k6는 CPU 샘플 최대 62%, 메모리 최대 552MiB로 병목은 아니었다.
- 부하는 반납 20건 동시 + 배경 40rps 한 가지다. 동시 반납 수, 풀 크기, PG 지연, 획득 대기 시간의 비율이 바뀌면 숫자(특히 시간 초과 수)는 크게 달라진다. 어느 조건이 격리되는가는 유지될 것으로 보지만 재지 않았다.
- 조건마다 3회다. 범위가 좁긴 하지만 1·2회차 중에 같은 호스트에서 캡처 도구(Chromium)를 몇 번 돌렸다.
- 지표와 `pg_stat_activity`는 1초 간격이라 1초보다 짧은 현상은 놓친다. 스레드 덤프는 실행마다 3장이다.
- 풀 크기를 바꾼 실험, `REQUIRES_NEW` 조건, B의 요청 스레드 포화는 재지 않았다. B-OSIV의 시간 초과가 A보다 많은 이유와 k6·서버 지연 차이의 원인(Tomcat 작업 큐)은 추정이다.

## 참고 자료

- HikariCP: [About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing) (풀 크기 출발점, 풀 교착을 피하는 최소 크기 `Tn × (Cm − 1) + 1`), [`ConcurrentBag.borrow`](https://github.com/brettwooldridge/HikariCP/blob/a4d93f4f85517f90e632b795486d7102e933d7ff/src/main/java/com/zaxxer/hikari/util/ConcurrentBag.java#L161-L203)
- PostgreSQL 18: [Client Connection Defaults](https://www.postgresql.org/docs/18/runtime-config-client.html) (`idle_in_transaction_session_timeout`, `transaction_timeout`, `lock_timeout`), [Deadlocks](https://www.postgresql.org/docs/18/explicit-locking.html#LOCKING-DEADLOCKS)
- Spring Framework 7.1 Javadoc: `TransactionalEventListener`(AFTER_COMMIT에서도 트랜잭션 자원이 활성일 수 있다는 경고), `TransactionSynchronization.afterCommit`·`afterCompletion`
- Spring Modulith: [Working with Application Events](https://docs.spring.io/spring-modulith/reference/events.html) (동기 리스너와 트랜잭션 경계, Event Publication Registry)
- 우아한형제들 기술블로그: HikariCP Dead lock에서 벗어나기 ([2663](https://techblog.woowahan.com/2663/), [2664](https://techblog.woowahan.com/2664/)) — 원인은 외부 API가 아니라 작업당 커넥션 2개. 같은 모양의 풀 교착 사례로만 인용
- IBM/mcp-context-forge [#2518](https://github.com/IBM/mcp-context-forge/issues/2518) — 외부 HTTP 응답을 트랜잭션 안에서 기다리다 `idle in transaction`으로 풀이 고갈된 사례
- 이 프로젝트: [EXP-02](../docs/experiments/EXP-02-pg-call-in-transaction.md), [DIAG-01](../docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md), [조건별 요약](../experiments/exp02-pg-in-tx/results/summary.md), [텍스트 근거](../experiments/exp02-pg-in-tx/results/evidence/), [MVP 설계 5.3 반납과 결제](../docs/03-mvp-design.md), [설계 리뷰 기록](../docs/study-log.md)
