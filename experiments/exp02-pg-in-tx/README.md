# EXP-02 실험 도구: PG 호출과 DB 트랜잭션 (커넥션 풀 고갈)

반납 유스케이스에서 PG 승인 호출이 DB 트랜잭션 안에 있으면, PG가 느릴 때(예: 25초) 커넥션 풀이 PG 응답을 기다리는 요청에 묶여
반납과 상관없는 API(주변 조회, 위치 보고)까지 멈추는지 같은 부하로 비교한다. 측정 결과와 결론은 `docs/experiments/EXP-02-*.md`에 쓴다
(이 폴더는 실행 도구만 둔다). 관련 문제: [P13 과부하 보호와 장애 격리](../../docs/01-problem-definition.md), [결제 탐지 플레이북](../../docs/04-observability-guide.md).

## 조건

| 조건 | 반납 흐름 | 코드 |
|---|---|---|
| **A** | 바깥 `@Transactional` 하나에 반납 + 결제. 결제 서비스의 구간 트랜잭션(`TransactionRunner`, 전파 REQUIRED)이 합류해 PG 호출이 트랜잭션 안에 들어간다 | `InTransactionReturn` |
| **B** | 반납 커밋 → 같은 요청 스레드에서 결제 (구간별 트랜잭션, PG 호출은 트랜잭션 밖) | `SplitTransactionReturn` |
| **C** | `@TransactionalEventListener(AFTER_COMMIT)` 리스너가 `@Async` 없이 결제 | `SyncAfterCommitPaymentListener` |
| **C-NS** | C와 같고, 결제 호출만 `PROPAGATION_NOT_SUPPORTED`로 감싸 끝난 반납 트랜잭션을 보류(suspend)한다. 결제 서비스의 구간이 각자 새 트랜잭션을 연다 | `SuspendingAfterCommitPaymentListener` |
| **D** | 운영 코드 그대로 (`RentalPaymentHandler`: `@Async` + AFTER_COMMIT) | 운영 반납 서비스 |
| **B-OSIV** | B + `spring.jpa.open-in-view=true` | B와 같음 |

- **C는 스모크 실행에서 결제를 하지 못했다**: 리스너가 커밋 뒤 afterCompletion 단계에서 돌아 `TransactionRunner`(REQUIRED)가 끝난 트랜잭션에 참여하고, 결제를 찾지 못해(`PAYMENT_NOT_FOUND`) 예외가 로그로만 남는다. 반납은 PG를 기다리지 않고 바로 끝난다 ([study-log Phase 3](../../docs/study-log.md#phase-3)). 그래서 커넥션 점유를 재는 조건 C-NS를 더했다. Spring 문서는 이 자리에서 `REQUIRES_NEW`를 권하지만, 결제 호출 전체를 `REQUIRES_NEW`로 감싸면 PG 호출이 새 트랜잭션 안에 들어가 A와 같아지므로 `NOT_SUPPORTED`를 쓴다.
- 실험 코드는 `apps/api/src/experiment/`(별도 소스셋)에 있고 실험 jar(`./gradlew :apps:api:experimentBootJar`)에만 들어간다. 서버 jar와 `./gradlew build`에는 영향이 없다.
- A·B·C에서는 운영 처리기(`RentalPaymentHandler`) 빈을 빼서 결제가 두 번 돌지 않게 한다 (`PgInTxExperimentConfig`).
- 반납 입구는 조건과 상관없이 `POST /experiments/rentals/{rentalId}/return` 하나다 (본문·`X-Member-Id` 헤더는 운영 반납 API와 같다).

## 구성

```mermaid
flowchart LR
    k6[k6 grafana/k6:1.8.3] -->|반납·주변 조회·위치 보고| app[api-exp<br/>CPU 2 / 메모리 2GB<br/>Pyroscope 에이전트]
    app -->|HikariCP 10| pg[(PostgreSQL 18<br/>DB whik_exp)]
    app -->|Feign 토스 API| wm[wiremock-pg<br/>승인 지연 25초]
    app -->|OTLP 지표 1초·트레이스·로그| lgtm[lgtm<br/>Grafana·Prometheus·Tempo·Loki·Pyroscope]
    app -->|wall·lock 프로파일| lgtm
    exp[postgres-exporter] -->|1초| lgtm
    pg --- exp
```

| 구성 요소 | 위치 |
|---|---|
| 실험 앱 이미지 | `infra/experiment/Dockerfile` (eclipse-temurin 25 JDK + Pyroscope 자바 에이전트 2.9.2 + Glowroot 0.14.8(붙이는 것은 opt-in)) |
| 가짜 PG 매핑 | `infra/experiment/wiremock/mappings/` (빌링키 발급, 빌링 승인, 취소, 주문 조회) |
| compose 서비스 | 루트 `compose.yaml`의 `wiremock-pg`, `api-exp`, `k6` (profile `experiment`, `bootRun`에서는 뜨지 않는다) |
| 대시보드 | `infra/observability/grafana/dashboards/exp02-connection-pool.json` → Grafana `EXP-02 커넥션 풀 고갈` (uid `exp02-pool`) |
| 부하 스크립트 | `k6/seed.js`(시드), `k6/warmup.js`(워밍업), `k6/load.js`(본 부하) |
| 실행 스크립트 | `run.sh` |
| 분석·캡처 | `analyze.mjs`(요약), `evidence.mjs`(텍스트 근거), `trace-info.mjs`(트레이스 펼치기), `guide-values.mjs`(사용 안내 글 수치, `results/guide-run-*.md`), `capture-run.mjs` + `shots.json`·`shots-otel-tour.json`·`shots-lgtm-guide.json` → `tools/capture/capture.mjs` |

## 실행

Docker Desktop이 켜져 있어야 한다. Git Bash에서 실행한다 (스크립트가 MSYS 경로 변환을 끈다).

```bash
experiments/exp02-pg-in-tx/run.sh A          # 처음 한 번은 jar·이미지를 빌드한다
SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh B
SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh C
SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh C-NS
SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh D
SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh B-OSIV
SKIP_BUILD=1 PG_DELAY_MS=35000 experiments/exp02-pg-in-tx/run.sh A   # PG 응답 시간 초과(Feign 30초)
SKIP_BUILD=1 CB=off experiments/exp02-pg-in-tx/run.sh A              # 서킷 브레이커가 열리지 않게
STOP_AFTER=1 SKIP_BUILD=1 experiments/exp02-pg-in-tx/run.sh D        # 끝나고 실험 컨테이너를 내린다
```

조건 하나는 약 4분(빌드 제외)이다. 실행 순서: 실험 앱 내림 → 실험 DB(`whik_exp`) 삭제·생성 → 가짜 PG 지연 0 → 실험 앱 기동(조건 반영, 암호화 키는 실행마다 새로 만들고 버림) → 시드 → 워밍업 → PG 지연 설정 → 본 부하 + 스냅숏 → 끝난 뒤 상태.

### 파라미터 (환경변수)

| 이름 | 기본값 | 뜻 |
|---|---|---|
| `N` | 20 | 동시에 보낼 반납 수 (= 시드 대여 수) |
| `WARMUP_RETURNS` | 2 | 워밍업에 쓸 반납 수 (PG 지연 0으로 반납·PG 호출 지표 시계열을 미리 만든다) |
| `EXTRA_DEVICES` | 50 | 대여와 상관없는 기기 수 (위치 보고 대상, 주변 조회 결과) |
| `PG_DELAY_MS` | 25000 | 가짜 PG 승인 지연. Feign 응답 대기는 30초 |
| `NEARBY_RPS`, `REPORT_RPS` | 20, 20 | 배경 트래픽 (일정 도착률) |
| `RETURN_AT`, `DURATION` | 30, 150 | 반납을 보내는 시각(초), 배경 트래픽 길이(초) |
| `PRE_VUS`, `MAX_VUS` | 1000, 1500 | k6 시나리오별 미리 만들 VU, 상한. 응답이 막히면 VU가 모자라 `dropped_iterations`가 생긴다 (아래 주의) |
| `CB` | on | `off`면 toss-payments 서킷 창을 1000건으로 늘려 사실상 열리지 않게 한다 |
| `SKIP_BUILD`, `STOP_AFTER` | 0, 0 | 빌드 건너뛰기, 끝나고 실험 컨테이너 내리기 |

### 메모리 관측 스위치 (opt-in, [DIAG-02](../../docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md))

기본은 모두 꺼져 있고, 꺼져 있으면 compose에 빈 값이 들어가 공식 EXP-02 조건과 같다. 켜면 실행 이름 끝에 `-alloc`, `-glowroot`, `-histo`, `-dump`, `-jfr`가 붙고 `meta.json`의 `memory`에 남는다. **켠 실행은 공식 수치에 섞지 않는다** (Full GC·에이전트가 지연을 바꾼다, DIAG-02 7장).

| 이름 | 하는 일 |
|---|---|
| `EXP_ALLOC=1` | Pyroscope 할당 프로파일 (`PYROSCOPE_PROFILER_ALLOC=512k`, `PYROSCOPE_ALLOC_LIVE=true`), 프로파일 라벨 `alloc=512k-live`. Grafana에서 `memory:alloc_in_new_tlab_bytes`, `memory:alloc_in_new_tlab_objects`, `memory:live` 종류가 생긴다 |
| `EXP_GLOWROOT=1` | Glowroot 0.14.8 에이전트 (`JDK_JAVA_OPTIONS=-javaagent:/opt/glowroot/glowroot.jar`), UI http://localhost:4000. 설정 `infra/experiment/glowroot/`(UI 0.0.0.0 바인드, JDBC 바인드 값·요청 파라미터 수집 끔). 쿼리 문자열과 외부 호출 URL은 여전히 기록된다 |
| `EXP_HISTO=-5,5,20,40,90` | 반납 기준 초마다 `jcmd 1 GC.class_histogram` → `histo-return±Ns.txt` (매번 Full GC) |
| `EXP_HEAPDUMP_AT=20` | 반납 기준 초에 `jcmd 1 GC.heap_dump` → `heap-return+Ns.hprof` (git 제외, 개인정보가 담길 수 있다) |
| `EXP_JFR=1` | 본 부하 동안 `JFR.start settings=profile path-to-gc-roots=true` → `exp02.jfr` |

분석·캡처 스크립트: `histo-diff.mjs`(히스토그램 시계열 표), `mat.sh`(MAT 1.17.0 headless, `build/tools/mat`에 내려받아 SHA-512 확인), `pyro-alloc.mjs`(Pyroscope 구간별 할당·live 요약), `memory-metrics.mjs`(Prometheus 힙·승격·GC 구간별), `capture-glowroot.sh`(반납 -25·+15·+90초에 Glowroot 화면), `shots-memory.json`(Pyroscope), `shots-glowroot.json`, `shots-mat.json`(MAT HTML 리포트, `--var M=file:///<run>/mat-Leak_Suspects`). 텍스트 근거는 `results/memory/`.

### 결과 (`runs/<시각>-<조건>/`, git 제외)

| 파일 | 내용 |
|---|---|
| `meta.json` | 조건, 커밋(`-dirty` 표시), 파라미터, 시작·끝 시각(`startMs`, `endMs`, 보정한 `k6StartMs`, `returnAtMs`), Grafana 주소, 환경 |
| `k6-summary.json`, `k6-stdout.txt` | k6 요약 (api 태그별 지연·실패율, `dropped_iterations`) |
| `k6-requests.csv.gz` | 요청별 기록 (지표 이름, 완료 시각(초), 값, status, scenario, api 태그) |
| `pg_stat_activity.csv` | 1초마다 실험 DB 세션 (state, xact_start, 트랜잭션 나이, wait_event, 쿼리 앞 160자) |
| `pg_locks.csv`, `relations.csv` | 1초마다 락 (relation은 oid, 이름은 relations.csv로 맞춘다) |
| `threaddump-return+{5,20,35}s.txt` | 반납 후 5·20·35초 스레드 덤프 (`jcmd Thread.print -l`, 텍스트. 요청·완료 시각은 `run.log`) |
| `docker-stats.csv` | 본 부하 동안 컨테이너(k6, api-exp, postgres, lgtm) CPU·메모리 (부하 생성기가 병목이 아닌지 확인) |
| `db-after.txt` | 끝난 뒤 결제·대여·PG 요청 기록 상태 분포 |
| `run.log`, `seed.json` | 진행 기록, 시드 ID |
| `analysis.json` | `analyze.mjs`가 뽑은 요약 (아래 요약) |

원시 결과는 커밋하지 않는다. EXP 문서에는 요약 표와 이 경로만 남긴다.

### 요약

```bash
node experiments/exp02-pg-in-tx/analyze.mjs experiments/exp02-pg-in-tx/runs/<run>... [--commit <해시>]   # Prometheus(9090)·Grafana(3000)가 떠 있어야 한다
```

실행마다 k6 지연·실패, Prometheus(Hikari·Tomcat·서버 지연·실행기·서킷), `pg_stat_activity` 스냅숏, 스레드 덤프 분류, 끝난 뒤 DB 상태를 뽑아
`runs/<run>/analysis.json`과 `results/runs.csv`(실행마다 한 줄, 커밋)에 쓴다. 조건별 중앙값·범위는 `results/summary.md`.

## 관측

- Grafana: `meta.json`의 `grafana` 주소 (대시보드 `EXP-02 커넥션 풀 고갈`, 변수 `job=whik-api-exp`, `db=whik_exp`).
- Tempo: Explore → Tempo → `{resource.service.name="whik-api-exp" && name=~"http post /experiments.*"}`. 반납 트레이스에 `connection`(커넥션 획득~반납, `acquired` 이벤트가 실제 획득 시각), `query`, `result-set`, Feign `HTTP POST` 스팬이 있다.
- Pyroscope: Explore → Pyroscope → `wall`, `{service_name="whik-api-exp", run="<runId>"}`. 라벨 `variant`, `osiv`, `run`으로 조건을 나눠 볼 수 있다.

### 캡처

```bash
cd tools/capture && npm ci && npm run setup    # 처음 한 번
node experiments/exp02-pg-in-tx/analyze.mjs experiments/exp02-pg-in-tx/runs/<run>        # analysis.json (상자 설명의 숫자)
node experiments/exp02-pg-in-tx/capture-run.mjs experiments/exp02-pg-in-tx/runs/<run> [--only hikari,http-p99,...]
```

- `capture-run.mjs`: 조건에 맞는 대표 트레이스를 Tempo에서 고르고(A: 가장 긴 반납·가장 긴 성공 주변 조회, C-NS: connection 스팬이 2개인 반납, B-OSIV: 1차 반납, 그 밖: 중앙값), `shots.json`의 캡처를 `tools/capture/capture.mjs`로 찍는다
- `shots.json`: 대시보드 패널·개요, Tempo 트레이스(스팬 행의 시간 구간에 상자), Tempo 검색, Pyroscope wall(Top Table을 `ConcurrentBag.borrow|SynchronousMethodHandler.invoke`로 거름), Loki(Hikari 시간 초과 로그 + trace_id 링크). 시간 범위는 모든 조건에서 반납 30초 전 ~ 90초 뒤, 빨간 상자는 반납 ~ +55초로 같다
- `shots-otel-tour.json`: 관측 도구 소개용 화면(PromQL Explore, SQL·Feign 스팬이 있는 평범한 트레이스, 로그 → 트레이스 링크, CPU 플레임 그래프). 파일 이름 `<YYYYMMDD>-otel-<도구>-<내용>.png`
- 저장: `docs/assets/captures/phase03/<YYYYMMDD>-P13-<도구>-exp02-<내용>-<조건>.png`. 캡처 설정 형식은 `tools/capture/capture.mjs` 머리 주석 참고

### 텍스트 근거와 트레이스

```bash
node experiments/exp02-pg-in-tx/evidence.mjs experiments/exp02-pg-in-tx/runs/<run>      # results/evidence/<조건>-<run>.txt
node experiments/exp02-pg-in-tx/trace-info.mjs <traceId> [--sql]                          # 스팬 시작·길이·이벤트(초), SQL 앞 90자
node experiments/exp02-pg-in-tx/trace-info.mjs --search '<TraceQL>' --start <초> --end <초>
```

`evidence.mjs`는 스레드 덤프 분류와 분류별 대표 스택, `pg_stat_activity` 스냅숏(`idle in transaction`이 가장 많은 순간, 반납 +10초), Loki의 Hikari 시간 초과·afterCompletion 예외 로그, 끝난 뒤 DB를 텍스트로 남긴다 (모니터링 가이드 8장). Tempo 검색 API는 앞자리 0을 뺀 트레이스 ID를 돌려줄 때가 있어 32자로 채워 쓴다.

## 주의

- **서킷 브레이커**: toss-payments 서킷(느린 호출 10초 이상 80%, 최소 10건, 창 20건)은 운영 설정 그대로다. 25초 지연이면 실행 중에 열릴 수 있고, 열린 뒤의 결제는 PG에 가지 않는다(`NOT_SENT`). 대시보드 15·16번 패널과 `db-after.txt`로 확인하고, 조건 비교에서 이 차이를 함께 적는다. 막고 싶으면 `CB=off`.
- **결제 안전망 배치는 켜져 있다** (운영과 같게): 누락 결제 스캔(1분), 결과 모름 대사(1분). 가짜 PG의 주문 조회는 항상 "없음"(404)으로 답하므로, 응답 시간 초과(`PG_DELAY_MS=35000`) 뒤 대사 결과는 실제 PG와 다르다.
- **k6 `dropped_iterations`**: 응답이 막히면 일정 도착률을 지키려고 VU가 더 필요하다. k6가 도중에 VU를 만들다 못 따라가면 요청을 보내지 못하고 `dropped_iterations`로 센다 (보낸 부하가 줄어든 것). 조건끼리 같은 부하를 비교하려면 `PRE_VUS`를 늘린다 (20rps × 45초 ≈ 900). 기본값을 50에서 1000으로 올렸다: A 시험 실행에서 `dropped_iterations` 0, VU 최대 1,811, k6 컨테이너 메모리 최대 약 536MiB·CPU 대부분 10% 아래.
- **시각**: k6 요청 기록의 시각은 초 단위·응답 완료 시각이다. `returnAtMs`는 k6 첫 요청 시각 + `RETURN_AT`으로 보정한 값이라 ±1초 오차가 있다. 스레드 덤프 시각은 `run.log`에 있다.
- **스레드 덤프는 jcmd로**: actuator `/actuator/threaddump`는 같은 Tomcat 요청 스레드에서 돈다. A처럼 200개가 다 막히면 덤프 요청도 줄을 서서, 시험 실행에서 +20초 덤프가 반납 후 51.8초에 찍혔다. 관리 엔드포인트도 장애 때 같이 막힌다는 뜻이다
- **새 시계열과 rate()**: lgtm의 Prometheus는 `created-timestamp-zero-ingestion`을 켜 두어 오류 응답처럼 실행 중에 처음 생긴 시계열도 `increase()`에 잡힌다. 그래도 워밍업으로 대상 시계열을 미리 만든다.
- Hikari 풀(10개, 획득 대기 30초)은 `application-exp.yml`에 실험 조건으로 고정했다.
