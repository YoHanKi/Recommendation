# 트랜잭션 안의 외부 API 호출은 커넥션 풀을 어떻게 고갈시킬까 (feat. HikariCP)

## 상황 — 어떤 서비스를 가정할까?

가령 공유 킥보드 대여 서비스라는 프로젝트가 있고, 여기서 이용자가 지도에서 주변 킥보드를 조회한다고 가정해 보자. 이용자는 킥보드를 골라 대여하고, 다 타면 반납한다. 주행 중인 킥보드는 몇 초마다 서버에 위치를 보고한다. 반납하면 요금이 확정되고, 등록해 둔 카드로 PG(결제 대행사) 결제가 나간다.

API 서버는 Spring Boot이고 커넥션 풀은 HikariCP(풀 크기 10)다. 주변 조회, 위치 보고, 반납이 모두 이 풀 하나를 쓴다. 이때 반납 API가 PG 승인을 DB 트랜잭션 안에서 호출한다면, PG가 느려질 때 무슨 일이 생길까?

## TL;DR

| 반납 → 결제 연결 방식 | 주변 조회 p99 | 결과 |
|---|---|---|
| A. `@Transactional` 하나로 감쌈 | **43.8초** | Hikari 대기 199, 요청 스레드 200개 중 190개가 커넥션 대기 |
| B. 트랜잭션 분리, 같은 스레드에서 결제 | 9.6ms | 반납 응답만 25초 |
| C. `@Async` 없는 AFTER_COMMIT 리스너 | 7.9ms | 반납 20건 모두 200인데 반납 경로로 저장된 결제는 0건 (3회 모두) |
| C-NS. C + `PROPAGATION_NOT_SUPPORTED` | 28.8초 | 커넥션 풀 교착. 반납 10건이 500으로 실패 |
| B-OSIV. B + OSIV 켬 | **44.3초** | 획득 시간 초과 189건 (A는 8건) |
| D. `@Async` + AFTER_COMMIT (운영 코드) | 8.3ms | 반납 23ms. 결제는 실행기 스레드 8개로 차례로 나가고, 서킷이 열린 뒤 2~4건은 PG에 못 갔다 |

가짜 PG 승인 지연 25초, Hikari 풀 크기 10, 반납 20건 동시 + 배경 트래픽 40rps, 조건마다 3회 중앙값이다 ([EXP-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/experiments/EXP-02-pg-call-in-transaction.md)).

결론: D를 쓴다. 다만 트랜잭션이 끝나는 시점과 커넥션이 풀로 돌아가는 시점은 다르고, 이번에 문제를 만든 건 대부분 커넥션이 돌아가는 시점이었다.

관측 도구 이야기는 [이전 글](https://velog.io/@dygks684/otel-lgtm-jvm-observability)에 있다.

## 발단 — 트랜잭션 안에서 PG를 부르면 어떻게 될까?

PG 호출이 반납 트랜잭션 안에 있으면 반납이 느려지는 건 당연하다. 문제는 반납과 상관없는 API다. 커넥션 10개가 모두 PG 응답을 기다리면 커넥션이 필요한 모든 API가 그 뒤에서 기다린다. 얼마나 멈추는지 직접 재현했다.

## 원인 코드 — 나눠 둔 트랜잭션이 왜 하나로 합쳐질까?

결제 서비스는 PG 호출이 트랜잭션 밖에 오도록 승인을 여러 구간으로 나눠 두었다.

```
payForRental(rentalId)
  tx.write { 결제 만들기 }    → 커밋
  tx.write { 승인 준비 }      → 커밋
  PG 승인 호출                ← 트랜잭션 밖
  tx.write { 결과 반영 }      → 커밋
```

`tx`는 `TransactionTemplate`을 감싼 클래스다. `TransactionTemplate`의 기본 전파는 `REQUIRED`라서, 바깥에 트랜잭션이 있으면 새로 열지 않고 합류한다.

```kotlin
// 조건 A: "반납이랑 결제는 한 트랜잭션이어야 안전하지 않나?"
@Transactional
fun returnAndPay(memberId: Long, rentalId: Long, latitude: Double, longitude: Double): RentalResult.Detail {
    val result = returnService.returnDevice(memberId, rentalId, latitude, longitude)
    paymentService.payForRental(rentalId)   // 안쪽 tx.write 구간이 전부 여기에 합류한다
    return result
}
```

결제 코드는 그대로인데 PG 호출이 트랜잭션 안으로 들어간다(조건 A). 운영 코드(D)는 `@Async` + `@TransactionalEventListener(AFTER_COMMIT)` 리스너로 반납 커밋 뒤에 결제를 시작한다.

## 비교 조건 — 무엇을 바꿔 가며 쟀을까?

반납 → 결제 연결 방식만 TL;DR 표의 6가지로 바꾸고 나머지는 고정했다. 앱은 컨테이너 CPU 2 / 메모리 2GB, Spring Boot 4.2.0이고, 풀 크기 10·`connectionTimeout` 30초·Tomcat 요청 스레드 200개는 모두 기본값이다. 가짜 PG 승인 지연은 Feign 응답 대기(30초)보다 짧은 25초로 잡았다. 주변 조회 20rps + 위치 보고 20rps를 150초 보내고, 30초 뒤 반납 20건을 동시에 보냈다.

## 결과 — 어떤 조건이 다른 API까지 멈췄을까?

3회 중앙값, 괄호는 최소~최대다.

| 조건 | 반납 p50 | 반납 실패 | 주변 조회 p99 | Hikari 대기 max | 획득 시간 초과 | `idle in transaction` max |
|---|---|---|---|---|---|---|
| A | 25.0s (25.0~25.1) | 0 | 43.8s (43.8~44.3) | 199 (198~199) | 8 (7~9) | 10 |
| B | 25.1s (25.1~25.2) | 0 | 9.6ms (8.5~12) | 0 (0~12) | 0 | 2 (1~8) |
| C | 33ms (23~33) | 0 | 7.9ms (7.8~11) | 0 | 0 | 3 (2~7) |
| C-NS | 30.1s (30.0~30.1) | **10** | 28.8s (28.7~28.8) | 209 | 35 (33~38) | 5 (4~7) |
| D | 23ms (21~28) | 0 | 8.3ms (7.2~8.5) | 0 | 0 | 1 (1~2) |
| B-OSIV | 25.1s | 0 | 44.3s (44.2~44.3) | 199 | 189 | 6 (5~7) |

A·C-NS·B-OSIV는 반납과 상관없는 API까지 느려졌다. 주변 조회 p50은 모든 조건에서 2.8~3.6ms라서 중앙값만 보면 아무 일도 없어 보인다.

## 추적 — 주변 조회는 왜 느려졌을까?

조건 A를 도구별로 따라갔다.

### 트레이스 — 느린 주변 조회의 커넥션 대기 확인하기

![느린 주변 조회 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-tempo-exp02-nearby-trace-A.png)

26.3초 걸린 주변 조회다. 커넥션 획득 요청부터 반환까지를 나타내는 `connection` 스팬이 26.3초 내내 이어지고, 실제 쿼리는 1ms도 안 걸린다. 같은 시각 앱 CPU는 2코어(200%) 기준 5~35%였다.

### Hikari 지표 — 커넥션 대기 요청 수 확인하기

![조건 A의 Hikari 커넥션](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-hikari-A.png)

active는 10/10으로 꽉 차고, 대기(pending)는 199까지 올라 50초 넘게 머문다.

![뭔가 잘못되어 가고 있는 거 같지? 크게 잘못되어 가고 있어](https://velog.velcdn.com/images/dygks684/post/7c2b04c2-2522-47eb-b3bb-deaaeb2dd628/image.png)

대기 수는 10~30 정도로 예상했다. 199에서 멈춘 건 기다리는 요청이 Tomcat 요청 스레드 200개를 다 차지해서다.

### 스레드 덤프 — 요청 스레드가 멈춘 위치 확인하기

반납 20초 뒤 스레드 덤프다 ([근거](https://github.com/YoHanKi/Recommendation/blob/main/experiments/exp02-pg-in-tx/results/evidence/A-20261206-155915-A.txt)).

```
# 요청 스레드 200개: PG 응답 대기(Feign 소켓 읽기) 10, 커넥션 대기 190
"http-nio-8080-exec-3"   TIMED_WAITING (parking)
	at com.zaxxer.hikari.util.ConcurrentBag.borrow(ConcurrentBag.java:192)      ← 여기
	...
	at com.whik.experiment.pgintx.InTransactionReturn$$SpringCGLIB$$0.returnAndPay(<generated>)
```

`ConcurrentBag.borrow`는 HikariCP가 커넥션을 빌려주는 메서드로, 유휴 커넥션이 없으면 `connectionTimeout`만큼 기다린다. 나머지 요청 스레드 10개는 `@Transactional` 안에서 PG 응답을 기다리며 커넥션 10개를 모두 점유하고 있었다.

### pg_stat_activity — DB 세션 상태 확인하기

![조건 A의 PostgreSQL 세션 상태](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-pg-activity-A.png)

빨간 선이 `idle in transaction` 세션 수다. 세션 10개가 약 25초씩 두 번 이 상태에 머문다. 10개 모두 마지막 쿼리가 PG 요청 기록(`pg_transactions`) INSERT이고 대기 이벤트는 `ClientRead`다. 앱은 트랜잭션을 연 채 PG 응답을 기다리고, DB는 앱의 다음 쿼리를 기다린다.

![This is fine](https://velog.velcdn.com/images/dygks684/post/4fa8f4ba-bfcc-4f94-9115-1494966d9ee2/image.jpg)

### 반납 트레이스 — PG 호출과 커넥션 점유 구간 확인하기

![50.6초 걸린 반납 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-A.png)

50.6초 걸린 2차 반납이다. 반납 20건 중 커넥션을 먼저 얻은 10건이 1차, 그 반환을 기다린 나머지 10건이 2차다. 위쪽 상자는 커넥션을 기다린 25.4초, 아래쪽 상자는 커넥션을 잡은 채 기다린 PG 승인 25초다. Feign `HTTP POST` 스팬이 `connection` 스팬 안에 있다.

### wall 프로파일 — 스레드가 시간을 쓴 곳 확인하기

반납 후 60초 동안 모든 스레드의 wall-clock 시간을 더했다.

![조건 A의 wall 프로파일](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-wall-A.png)

커넥션 대기(`ConcurrentBag.borrow`) 2.63시간, PG 호출(`SynchronousMethodHandler.invoke`) 7.70분, 전체 4.03시간이다. D는 PG 호출이 6.85분으로 비슷하고 커넥션 대기는 목록에 없다.

서비스를 멈춘 건 느린 PG가 아니라 커넥션을 잡은 채 PG를 기다린 요청 10개였다.

### 시간 초과 — 획득 시간 초과가 적었던 이유 확인하기

A에서는 요청 199개가 커넥션을 기다렸는데 획득 시간 초과는 8건뿐이었다. PG 지연(25초)이 `connectionTimeout`(30초)보다 짧아서다. 1차 반납이 25초 만에 커넥션을 반환하니 대부분 30초가 되기 전에 커넥션을 가져갔다.

PG 지연을 35초로 올려 한 번 더 돌렸다. 1차 반납이 Feign 시간 초과(30초)까지 커넥션을 잡고 있었고, 2차 반납 10건은 획득 대기 30초를 넘겨 500으로 실패했다. 대여 10건은 진행 중으로 남았다. 킥보드는 세웠는데 요금은 계속 오른다.

## 풀을 키우면 되지 않을까?

측정하지 않고 계산만 했다. 반납 한 건이 커넥션을 25초 점유하면 반납 처리량 상한은 풀 크기 10에서 초당 0.4건(10 ÷ 25초), 20에서 0.8건이다. 상한만 오르고 구조는 같아서, 동시 반납이 풀 크기를 넘으면 다시 모든 커넥션이 PG를 기다린다. PostgreSQL은 커넥션 하나가 프로세스 하나라 DB 부담도 커진다. PG를 기다리는 동안 커넥션을 점유하지 않게 바꿔야 한다.

## B와 D는 어땠을까?

B에서는 PG를 기다리는 동안 커넥션이 풀에 돌아가 있다. 다만 반납 20건이 요청 스레드 20개를 25초씩 점유했다(Tomcat busy 최대 22). 동시 반납이 요청 스레드 수(200)에 가까워지면 스레드 풀에서 같은 문제가 생길 수 있다(재지 않음). D는 결제를 실행기로 넘기고 요청 스레드를 바로 반환한다. 예상과 다른 결과는 '`@Async` 없이 반납 응답만 빨리 주자'는 버전들에서 나왔다.

## 반전 1 — 커밋 뒤에 결제했는데 왜 사라졌을까?

C는 D에서 `@Async`만 뺐다. 지표만 보면 D만큼 빠르다. 그런데 실험이 끝난 뒤 DB를 조회하니 이랬다 ([근거](https://github.com/YoHanKi/Recommendation/blob/main/experiments/exp02-pg-in-tx/results/evidence/C-payment-lost.txt)).

```
# 결제: APPROVED 2, IN_PROGRESS 1
# 대여: ENDED 20 (반납은 됐는데 결제 안 됨), PAID 2
```

남은 결제 3건은 반납 경로가 아니라 1분마다 도는 누락 결제 스캔이 만들었다. 3회 모두 같았다. 알림이 울리지 않는 장애다.

AFTER_COMMIT 리스너가 돌 때 커밋은 끝났지만 트랜잭션 정리는 아직이다. Spring Framework 7.1.0·Hibernate 7.4.15 소스와 트레이스로 확인한 순서다.

```
processCommit
  doCommit                     DB 커밋 끝
  triggerAfterCompletion       ← AFTER_COMMIT 리스너가 여기서 돈다
    TransactionTemplate(REQUIRED): EntityManager가 아직 스레드에 있음 → 합류
    persist(Payment)           트랜잭션이 진행 중이 아니라 IDENTITY INSERT를 미룸, id = 0
    findById(0)                없음 → PAYMENT_NOT_FOUND → 로그만 남기고 삼킴
  cleanupAfterCompletion       EntityManager 정리 (미뤄진 INSERT는 버려짐) → 반납 응답 200
```

트레이스에도 `insert into payments`가 없고, Loki에는 `PAYMENT_NOT_FOUND`가 20줄 있었다. `@TransactionalEventListener` Javadoc에도 이 경고가 있다.

> any data access code triggered at this point will still "participate" in the original transaction, but changes will not be committed

누락 결제 스캔이 결국 메우지만, 한 건에 25초씩 차례로 처리해서 20건이면 8분 넘게 걸린다(20 × 25초 = 500초, 계산값).

## 반전 2 — 전파 옵션만 바꿨는데 왜 풀이 멈췄을까?

합류가 문제라면 막으면 된다. C-NS는 결제 호출을 `PROPAGATION_NOT_SUPPORTED`로 감싸 반납 트랜잭션을 보류(suspend)하고, 결제 구간이 각자 새 트랜잭션을 열게 했다. Spring 문서는 `REQUIRES_NEW`를 권하지만, 결제 전체를 `REQUIRES_NEW`로 감싸면 PG 호출이 다시 트랜잭션 안에 들어간다.

결과는 A보다 나빴다. 30초 획득 시간 초과가 나기 전까지 PG 호출은 한 건도 나가지 않았다 ([근거](https://github.com/YoHanKi/Recommendation/blob/main/experiments/exp02-pg-in-tx/results/evidence/C-NS-20261206-160951-C-NS.txt)).

```
"http-nio-8080-exec-1"   TIMED_WAITING (parking)
	at com.zaxxer.hikari.util.ConcurrentBag.borrow(...)            ← 두 번째 커넥션을 기다린다
	at com.whik.application.payment.PaymentService.payForRental(...)
	...
	at com.whik.application.rental.ReturnService$$SpringCGLIB$$0.returnDevice(...)   ← 첫 번째 커넥션은 아직 여기 있다
```

트랜잭션을 보류해도 커넥션은 풀로 돌아가지 않는다. `JpaTransactionManager.doSuspend`는 EntityManager와 커넥션을 스레드에서 떼어 보관할 뿐이다. 게다가 Spring이 Hibernate에 설정하는 `DELAYED_ACQUISITION_AND_HOLD` 때문에 커넥션은 EntityManager가 닫힐 때 풀로 돌아간다. 반납 트랜잭션의 EntityManager는 리스너가 끝나야 닫힌다.

그래서 반납 한 건이 커넥션을 두 개 쓴다. 반납 10건이 커넥션 10개를 잡은 채 리스너에 들어가면 10건 모두 커넥션 하나를 더 기다린다. 풀에 남은 커넥션이 없으니 아무도 진행하지 못하고, 30초 획득 시간 초과가 나야 풀린다. 먼저 들어간 10건은 결제 예외가 C처럼 삼켜져 200으로 끝났고, 나머지 10건은 반납용 커넥션부터 못 가져와 500이 됐다.

![C-NS 반납 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-C-NS.png)

첫 `connection` 스팬은 반납 커밋(약 12ms) 뒤에도 30초 동안 열려 있고, 두 번째 `connection`은 30초를 기다리다 오류로 끝난다.

PostgreSQL의 데드락 감지는 DB 안의 락 순환만 찾으므로 이 교착은 잡지 못한다. 보류된 커넥션은 커밋이 끝났으니 DB에서는 그냥 `idle`이다.

![C-NS의 PostgreSQL 세션 상태](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-pg-activity-C-NS.png)

A와 같은 패널인데 `idle in transaction` 빨간 선이 없다. Hikari 지표, 스레드 덤프, `connection` 스팬 길이로만 확인할 수 있다. 대기가 200을 넘어 209까지 오른 건 `task-*` 스레드도 함께 기다렸기 때문으로 추정한다.

우아한형제들의 [HikariCP Dead lock 글](https://techblog.woowahan.com/2664/)은 `hibernate_sequence` 채번 때문에 작업 하나가 커넥션 두 개를 쓴 사례다. 원인은 달라도 구조는 같다.

## 반전 3 — 트랜잭션을 나눴는데 왜 커넥션은 그대로일까?

B-OSIV는 B에 OSIV(Open Session In View)만 켰다. PG 호출은 트랜잭션 밖인데 결과는 A와 거의 같았다.

![B-OSIV 반납 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-tempo-exp02-return-trace-B-OSIV.png)

`connection` 스팬 하나가 25.05초짜리 요청 전체를 덮는다. 반납 커밋(19ms)과 결제 구간 커밋(28·35ms)이 끝났는데도 커넥션은 열려 있다.

OSIV는 요청 시작에 EntityManager를 열고 요청이 끝날 때 닫는다. 여기에 `DELAYED_ACQUISITION_AND_HOLD`가 겹쳐서 EntityManager가 처음 가져온 커넥션을 요청이 끝날 때까지 잡고 있다. PostgreSQL에서는 이 커넥션도 `idle`로 보인다. Spring Boot는 `spring.jpa.open-in-view`를 설정하지 않으면 켜 두고 경고만 남긴다.

획득 시간 초과가 A보다 많은 건 2차 반납 10건이 커넥션을 한꺼번에 가져갔기 때문으로 보인다. A에서는 2차 반납이 두 번에 나눠 커넥션을 가져갔고, 그 사이 0.5초 동안 배경 요청이 커넥션을 썼다. 왜 나뉘는지는 확인하지 못했다(미검증).

## D는 문제가 없을까?

반납 응답에서 뺀 PG 대기 25초는 실행기로 옮겨 갔다.

### @Async 실행기 — 결제가 처리되는 순서 확인하기

Spring Boot 기본 실행기(`applicationTaskExecutor`)는 코어 8, 대기열 무제한이다. PG 호출은 반납 후 0초에 8건, 25~26초에 8건, 50~51초에 2~3건 시작했고, 마지막 결제는 반납 후 약 75초에 끝났다.

![D의 @Async 실행기](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-async-executor-D.png)

active가 8에서 더 오르지 않고 대기열(노란 선)이 25초마다 계단처럼 줄어든다.

### 서킷 브레이커 — 서킷이 열리는 시점 확인하기

서킷은 호출이 최소 10건 쌓인 뒤 느린 호출(10초 이상)이 80%를 넘으면 열린다. 두 번째 묶음 8건이 느린 호출로 기록된 시점(반납 후 51~52초, 누적 16건)에 서킷이 열렸고, 그 뒤 결제 2~4건은 PG에 가지 않고 `NOT_SENT`로 남았다.

A에서도 서킷은 반납 후 52초에 열렸지만, 반납 20건의 PG 호출이 모두 그 전에 나가서 결제 22건(워밍업 2건 포함)이 모두 승인됐다. 서킷을 끄고 돌린 A도 주변 조회 p99가 43.8초로 같았다. 이 실험에서 서킷 브레이커는 커넥션 풀 고갈을 막지 못했다. 느린 호출로 판단하려면 호출이 끝나야 하고, 그때는 이미 풀이 25초 동안 막혀 있다.

### 트레이스 — 반납과 결제 트레이스 연결 확인하기

![D의 Tempo 검색](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-tempo-exp02-search-D.png)

결제 SQL·Feign 스팬이 반납 트레이스에 붙지 않고 부모 없는 트레이스로 남는다. `@Async` 실행기에 관측 컨텍스트가 전파되지 않아서다. `ContextPropagatingTaskDecorator`로 풀 수 있다고 보지만 미검증이다.

## 정리 — 무엇을 지켜봐야 할까?

D를 유지하되 이유가 바뀌었다. 'PG 호출이 트랜잭션 밖'은 C, C-NS, B-OSIV도 만족했지만 셋 다 문제가 생겼다. 이제 D를 고르는 이유는 하나다. 반납 요청이 끝나면 커넥션과 요청 스레드가 확실히 반환된다.

- `@Async` 없는 AFTER_COMMIT 리스너에서 DB를 쓰는 코드는 테스트나 규칙으로 막는다.
- OSIV는 꺼 둔다.
- D를 쓰면 실행기 크기와 `NOT_SENT` 결제가 메워지는 시간을 따로 확인한다.

알림 후보(기준값은 가정):

| 알림 후보 | 이번 실험에서 |
|---|---|
| `hikaricp_connections_pending > 0`이 30초 지속 | A는 반납 후 2초 만에 199. A·C-NS·B-OSIV 모두 200 가까이 올랐다 |
| `idle in transaction` 트랜잭션 나이 > 5초 | A만 잡는다. C-NS·B-OSIV는 `idle`이다 |
| PG 클라이언트 지연 p99 > 5초 | 원인(외부)이 먼저 보인다 |

풀 크기는 처음부터 끝까지 10이었다. 늘어난 건 커넥션이 아니라 커넥션을 기다리는 요청이었다.

![It's not the DB / There's no way it's the DB / It was the connection pool](https://velog.velcdn.com/images/dygks684/post/38730b45-14a8-4289-a521-a2238994dfb9/image.png)

## 한계

- 가짜 PG의 고정 지연이다. 실제 PG 장애는 지연이 고르지 않고 연결 거부·5xx가 섞인다.
- 한 호스트, 한 가지 부하다. 동시 반납 수·풀 크기·PG 지연·획득 대기 시간의 비율이 바뀌면 숫자(특히 시간 초과 수)는 달라진다.

## 참고 자료

- HikariCP: [About Pool Sizing](https://github.com/brettwooldridge/HikariCP/wiki/About-Pool-Sizing), [ConcurrentBag.java](https://github.com/brettwooldridge/HikariCP/blob/a4d93f4f85517f90e632b795486d7102e933d7ff/src/main/java/com/zaxxer/hikari/util/ConcurrentBag.java#L161-L203)
- Spring Framework 7.1 Javadoc: `TransactionalEventListener`
- 실험 기록: [EXP-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/experiments/EXP-02-pg-call-in-transaction.md), [DIAG-01](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)
