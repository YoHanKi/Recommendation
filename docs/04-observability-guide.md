# 모니터링·진단 가이드

> Phase 3(데이터 투입)부터 측정하거나 문제를 쫓을 때 펼쳐 보는 문서다.
> **무엇이 깨졌는지 어떤 수치로 알아채고, 어떤 도구로 원인을 좁히고, 무엇을 캡처해 남길지**를 문제별로 미리 정해 둔다.
>
> - 기준값(임계치)은 [문제 정의서](01-problem-definition.md)의 목표와 **이 서비스의 가정**에서 나왔다. 측정 전이므로 실제 값은 모두 `TBD`다.
> - 도구는 후보다. Phase 3을 시작할 때 고르고, 사소한 도구 선택은 현업 관례를 따른다 (ADR 대상 아님).
> - 메모리 분석은 [메모리 분석 가이드](05-memory-analysis-guide.md), 이용자 행동 분석은 [사용자 분석 계획](service/user-analytics.md)에 따로 있다.

---

## 목차

1. [관측 대상](#1-관측-대상)
2. [보는 방법: RED, USE, 정합성, 비즈니스](#2-보는-방법-red-use-정합성-비즈니스)
3. [도구 후보](#3-도구-후보)
4. [항상 켜 두는 기본 대시보드](#4-항상-켜-두는-기본-대시보드)
5. [문제별 탐지 플레이북](#5-문제별-탐지-플레이북)
6. [정합성 감시 쿼리](#6-정합성-감시-쿼리)
7. [알림 규칙 초안](#7-알림-규칙-초안)
8. [캡처 규칙](#8-캡처-규칙)

---

## 1. 관측 대상

```mermaid
flowchart LR
    SIM[시뮬레이터<br/>가상 기기·가상 이용자] -->|HTTP| TOM[Tomcat 요청 스레드]
    LT[부하 도구] -->|HTTP| TOM
    TOM --> SVC[application 서비스]
    SVC --> HK[HikariCP 커넥션 풀]
    HK --> PG[(PostgreSQL)]
    SVC -. 커밋 후 이벤트 .-> ASYNC[@Async 실행기<br/>반납 후 결제]
    ASYNC --> PGW[PG 호출<br/>OpenFeign + Resilience4j]
    SCH[@Scheduled 스케줄러<br/>명령 시간 초과 5초 · 예약 만료 30초<br/>작업 생성·결제 누락·대사 1분 · 파기 매일] --> SVC
    JVM[JVM 힙·GC·스레드] --- TOM
    JVM --- ASYNC
    JVM --- SCH
```

병목과 장애는 대부분 **화살표가 만나는 곳**에서 생긴다. 요청 스레드가 커넥션을 기다리는 곳, 비동기 실행기의 대기열, 하나뿐일 수 있는 스케줄러 스레드, DB 락 대기가 그렇다.

| 계층 | 이 프로젝트에서 특히 볼 것 |
|---|---|
| 클라이언트(시뮬레이터·부하 도구) | 보낸 요청 수와 서버가 처리한 수의 차이, 클라이언트 쪽 지연 |
| API (Tomcat) | 엔드포인트별 처리량·오류율·지연, 요청 스레드 포화 |
| 커넥션 풀 | 사용 중 커넥션, **대기 중 요청 수**, 커넥션 획득 시간 |
| PostgreSQL | 느린 쿼리, 실행 계획, 락 대기, 교착, 죽은 튜플(dead tuple), WAL·체크포인트 |
| 비동기 실행기 | 활성 스레드, **대기열 길이**, 처리 지연 |
| 스케줄러 | 작업별 실행 시간, 주기 밀림, 작업 간 간섭 |
| 외부 PG | 응답 시간, 결과 분포(성공·거절·결과 모름), 서킷 상태 |
| JVM | 힙 사용량(GC 후 기준선), GC 멈춤 시간, 할당 속도, 스레드 수 |

---

## 2. 보는 방법: RED, USE, 정합성, 비즈니스

문제는 네 종류의 신호로 잡는다. 앞의 둘은 업계 표준 방법론이고, 뒤의 둘은 이 도메인에 꼭 필요해서 더한다.

| 방법 | 대상 | 보는 것 | 예 |
|---|---|---|---|
| **RED** | 요청을 받는 것 (API, 엔드포인트) | Rate(처리량), Errors(오류율), Duration(지연 분포) | 주변 조회 초당 요청, 5xx 비율, p50·p95·p99 |
| **USE** | 자원 (CPU, 커넥션 풀, 스레드 풀, 디스크) | Utilization(사용률), Saturation(포화·대기), Errors | 커넥션 10개 중 10개 사용 + 대기 30건 |
| **정합성 감시** | 데이터 | "절대 일어나면 안 되는 상태"의 건수 | 한 기기에 진행 중 대여 2건, 쿠폰 초과 발급 |
| **비즈니스 지표** | 서비스 결과 | 이용자가 겪는 결과 | 잠금 해제 성공률, 반납 → 결제 완료 시간 |

**왜 정합성 감시를 따로 두나.** 동시 대여가 2건 성공해도 API는 200을 두 번 돌려줄 뿐이다. RED·USE 지표에는 아무것도 안 보인다. 정합성 문제는 **데이터를 직접 세는 쿼리**로만 탐지된다 (6장).

**지연은 평균을 보지 않는다.** 평균은 느린 소수를 숨긴다. 분포(p50·p95·p99·최대)를 보고, 히스토그램이나 히트맵으로 캡처한다.

---

## 3. 도구 후보

Phase 3 시작 때 고른다. 표의 "캡처할 화면"은 고른 도구와 상관없이 남겨야 할 것이다.

| 영역 | 후보 | 캡처할 화면 |
|---|---|---|
| 애플리케이션 지표 노출 | Spring Boot Actuator + Micrometer (Prometheus 형식) | `/actuator/metrics/{이름}` 응답 |
| 지표 저장·대시보드 | Prometheus + Grafana / (대안) VictoriaMetrics | 패널 시계열, 히트맵 |
| 부하 생성 | k6 / nGrinder / Gatling / 시뮬레이터 자체 | 부하 도구 요약 결과(요청 수, 실패율, 지연 분포) |
| DB 쿼리 통계 | `pg_stat_statements` | 총 시간 상위 쿼리 표 |
| DB 실행 계획 | `EXPLAIN (ANALYZE, BUFFERS)`, `auto_explain`, 계획 시각화(explain.dalibo.com 등) | 실행 계획 트리 |
| DB 상태 | `pg_stat_activity`, `pg_locks`, `pg_stat_user_tables`, `pg_stat_database`, `pg_stat_io`, postgres_exporter | 락 대기 목록, 테이블별 dead tuple |
| 분산 추적 | Micrometer Tracing + OpenTelemetry → Grafana Tempo / Jaeger / Zipkin | 요청 하나의 구간별 시간(span) |
| 로그 | 구조화 로그(JSON) + Loki / ELK | 오류 로그 검색 결과 |
| CPU 프로파일링 | async-profiler, JFR + JDK Mission Control, IntelliJ Profiler | 플레임 그래프 |
| 메모리 | JFR, `jcmd`, Eclipse MAT, VisualVM | [메모리 분석 가이드](05-memory-analysis-guide.md) |
| 컨테이너 자원 | `docker stats`, cAdvisor | CPU·메모리 사용률 |

> 도입 순서 제안: (1) Actuator + Micrometer → (2) Prometheus + Grafana + postgres_exporter → (3) `pg_stat_statements` → (4) 프로파일러는 필요할 때 → (5) 분산 추적은 "어느 구간이 느린지" 로그와 지표로 못 찾을 때.

---

## 4. 항상 켜 두는 기본 대시보드

부하를 걸 때마다 같은 화면을 띄워 두고 캡처한다. 지표 이름은 Micrometer·Spring Boot 기본 이름 기준이다 (도구를 고른 뒤 실제 이름을 확인해 갱신한다).

> 구현: 저장소 대시보드는 `infra/observability/grafana/dashboards/`에 두고 lgtm의 Grafana가 읽는다 (폴더 `whik`). 커넥션 풀·Tomcat·HTTP·PG 호출·PostgreSQL 세션·JVM 스레드·서킷 브레이커를 한 화면에 모은 것이 `EXP-02 커넥션 풀 고갈`(uid `exp02-pool`)이다. 실제 Prometheus 지표 이름은 [study-log Phase 3](study-log.md#phase-3)에 있다. 실험 실행 도구는 [experiments/exp02-pg-in-tx](../experiments/exp02-pg-in-tx/README.md).

### 4.1 API (RED)

| 패널 | 지표 | 해석 |
|---|---|---|
| 엔드포인트별 처리량 | `http.server.requests` count / s, `uri` 태그별 | 부하 도구가 보낸 양과 같은가 |
| 엔드포인트별 오류율 | 같은 지표의 `status` 4xx·5xx 비율 | 409(경합), 5xx(서버) 구분 |
| 엔드포인트별 지연 | `http.server.requests` 히스토그램 p50·p95·p99 | SLO와 비교 |
| 요청 스레드 | `tomcat.threads.busy` / `tomcat.threads.config.max` | 최대치에 붙으면 요청이 대기열로 간다 |

### 4.2 커넥션 풀 (USE)

| 패널 | 지표 | 해석 |
|---|---|---|
| 사용 중 / 최대 | `hikaricp.connections.active` / `hikaricp.connections.max` | 최대에 붙어 있으면 포화 |
| **대기 중 요청** | `hikaricp.connections.pending` | 0이 아니면 DB 앞에서 줄 서고 있다. 지연의 1순위 원인 |
| 획득 시간 | `hikaricp.connections.acquire` | 요청 지연 중 "커넥션 기다린 시간" |
| 사용 시간 | `hikaricp.connections.usage` | 커넥션을 오래 쥐는 코드(긴 트랜잭션, 트랜잭션 안 외부 호출) |
| 획득 시간 초과 | `hikaricp.connections.timeout` | 늘어나면 요청이 실패하기 시작 |

### 4.3 비동기·스케줄러

| 패널 | 지표 | 해석 |
|---|---|---|
| `@Async` 실행기 | `executor.active`, `executor.queued`, `executor.pool.size` | 대기열이 계속 늘면 결제가 밀리고 메모리도 는다 |
| 스케줄 작업 실행 시간 | `tasks.scheduled.execution` (작업별) | 주기보다 길어지면 다음 실행이 밀린다 |
| 스케줄러 스레드 | 스레드 덤프의 스케줄러 스레드 이름·상태 | 아래 P10 참고 |

### 4.4 JVM

| 패널 | 지표 | 해석 |
|---|---|---|
| 힙 사용량 | `jvm.memory.used{area=heap}` | 톱니 모양이 정상. **GC 직후 바닥이 계속 오르면** 누수 의심 |
| GC 멈춤 | `jvm.gc.pause` (count, max, 합계) | 지연 p99 튐과 시각이 겹치는지 |
| 할당 속도 | `jvm.gc.memory.allocated` / s | 요청당 할당이 많은 코드 탐지 |
| 스레드 | `jvm.threads.live`, `jvm.threads.states` | BLOCKED·WAITING 급증 |
| CPU | `process.cpu.usage`, `system.cpu.usage` | 지연이 CPU 포화 때문인가 |

### 4.5 PostgreSQL

| 패널 | 출처 | 해석 |
|---|---|---|
| 트랜잭션 처리량 | `pg_stat_database.xact_commit`, `xact_rollback` | 롤백 비율 증가 = 충돌·오류 |
| 캐시 적중률 | `blks_hit / (blks_hit + blks_read)` | 데이터가 메모리에 안 들어가기 시작하면 떨어진다 |
| 교착 | `pg_stat_database.deadlocks` | 0이 아니면 즉시 원인 추적 |
| 락 대기 | `pg_stat_activity`의 `wait_event_type = 'Lock'` 건수 | 동시성 경합 |
| 활성 연결 상태 | `pg_stat_activity.state` (`active`, `idle in transaction`) | `idle in transaction`이 오래 남으면 트랜잭션을 열어 둔 채 다른 일을 하는 코드 |
| 테이블별 dead tuple | `pg_stat_user_tables.n_dead_tup`, `last_autovacuum` | 갱신·삭제가 많은 테이블(devices, location_reports)의 비대화 |
| 테이블별 순차 스캔 | `seq_scan`, `seq_tup_read` | 인덱스를 못 타는 조회 |
| 테이블 크기 | `pg_total_relation_size` | 위치 보고 테이블 증가 속도 |
| 상위 쿼리 | `pg_stat_statements` (`total_exec_time`, `mean_exec_time`, `calls`, `rows`) | 가장 비싼 쿼리 찾기 |

---

## 5. 문제별 탐지 플레이북

각 문제를 같은 틀로 쓴다.

- **증상**: 이용자나 운영자가 겪는 것
- **탐지 지표**: 먼저 보는 수치와 기준값 (가정)
- **원인 좁히기**: 다음에 볼 도구·쿼리
- **재현 방법**: 시뮬레이터·부하 도구로 일부러 만드는 법
- **캡처 체크리스트**: 진단 기록(DIAG)에 남길 화면

---

### P1. 주변 기기 조회

**증상**: 지도가 늦게 뜬다. 기기 수가 늘수록 느려진다. 경계 근처 기기가 안 보인다.

**탐지 지표**

| 지표 | 기준값 (가정) | 측정값 |
|---|---|---|
| `GET /api/v1/devices/nearby` p99 | 10x(기기 10만 대)에서 < 100ms | TBD |
| 응답 기기 수 분포 | 줌아웃 시 수천 건 이상이면 응답 크기 문제 | TBD |
| `pg_stat_statements` 주변 조회 쿼리 mean / rows | 반환 행 대비 읽은 행 비율 | TBD |
| 누락 검사 (정답 집합과 비교) | 0건 | TBD |

**원인 좁히기**

1. `EXPLAIN (ANALYZE, BUFFERS)`로 주변 조회 쿼리 실행 계획을 본다.
   - `ix_devices_lat_lng (latitude, longitude)` 복합 B-tree는 **첫 컬럼(위도) 범위만** 인덱스로 좁히고, 경도는 그 범위 안에서 걸러낸다. 계획에서 `Index Cond`와 `Filter`(또는 `Rows Removed by Filter`)를 구분해 본다.
   - `Buffers: shared hit / read`: 읽은 페이지 수. 위도 띠 하나가 서울 동서 전체를 덮으므로 기기 수에 비례해 늘어나는지 확인.
2. 기기 수 1x → 10x에서 같은 쿼리의 읽은 행 수·버퍼 수 변화를 비교한다 (선형 증가 = 구조적 한계).
3. 위치 보고가 동시에 들어오는 상황과 아닌 상황을 비교한다. `devices` 행 갱신(UPDATE)이 많으면 dead tuple과 인덱스 갱신이 조회도 느리게 만든다 (`n_dead_tup`, HOT 갱신 비율 `n_tup_hot_upd / n_tup_upd`).
   - 위도·경도가 인덱스 컬럼이라 위치가 바뀌는 갱신은 HOT 갱신이 될 수 없다. 이 비율이 낮게 나오는 것이 정상이며, 그 비용이 얼마인지가 관찰 포인트다.

**재현 방법**: 기기 1만 → 10만 대를 서울 범위에 분포(균일 + 역·업무지구 밀집)로 넣고, 주변 조회만 일정 RPS로 보낸다. 같은 조건에 위치 보고를 함께 걸어 한 번 더 잰다.

**캡처 체크리스트**
- [ ] 주변 조회 지연 p50·p99 패널 (1x, 10x, 위치 보고 동시 부하)
- [ ] 실행 계획 (1x, 10x) — `Index Cond`, `Rows Removed by Filter`, `Buffers` 부분이 보이게
- [ ] `pg_stat_statements` 상위 쿼리 표
- [ ] `devices` 테이블의 `n_tup_upd`, `n_tup_hot_upd`, `n_dead_tup`

---

### P2. 동시성: 대여·예약·쿠폰·진행 중 대여 1건 제한

**증상**: 한 기기를 두 사람이 빌렸다. 쿠폰 한 장이 두 대여에 묶였다. 한 회원이 두 대를 빌렸다. 409가 갑자기 많이 난다.

**탐지 지표**

| 지표 | 기준값 | 측정값 |
|---|---|---|
| 정합성 감시 쿼리 결과 (6.1 ~ 6.4) | 항상 0건 | TBD |
| 409 비율 (`CONCURRENT_UPDATE` 등) | 경합 실험 중에만 증가해야 함 | TBD |
| `pg_stat_database.deadlocks` | 0 | TBD |
| 락 대기 세션 수 | 대책 도입 후 비교 대상 | TBD |
| 낙관적 락 실패 횟수 (`ObjectOptimisticLockingFailureException` 로그·카운터) | 대책별 비교 | TBD |

**원인 좁히기**

1. 감시 쿼리로 깨진 행을 찾고, 해당 행의 생성 시각을 1ms 단위로 비교한다 (동시 요청이 같은 순간에 들어왔는지).
2. 로그에서 두 요청의 트랜잭션 구간을 비교한다: 둘 다 "AVAILABLE을 읽은 뒤" 갱신했는가 (읽기-확인-쓰기 경합).
3. 대책을 넣은 뒤에는 `pg_locks` + `pg_stat_activity`로 **누가 누구를 기다리는지** 본다 (`pg_blocking_pids()`).

**재현 방법**: 같은 기기에 동시 요청 N건(10, 100, 1,000)을 한 번에 보낸다. 요청을 동시에 출발시키는 장치(예: 시작 신호를 기다렸다 한 번에 쏘는 `CountDownLatch`)가 없으면 경합이 잘 안 생기므로 반드시 넣는다. 쿠폰 묶기, 예약, 같은 회원의 대여 두 건도 같은 방식으로.

**캡처 체크리스트**
- [ ] 대책 없음: 감시 쿼리 결과 (깨진 건수)
- [ ] 대책별: 성공 건수, 409 건수, 지연 p99, 락 대기 세션 수
- [ ] 락 대기 중인 `pg_locks` / `pg_blocking_pids()` 결과
- [ ] 교착이 났다면 PostgreSQL 로그의 deadlock 상세

---

### P3. 위치·상태 수집

**증상**: 위치 보고량을 늘리면 API 전체가 느려진다. 지도 위 기기 위치가 늦게 바뀐다. DB 디스크가 빠르게 찬다.

**탐지 지표**

| 지표 | 기준값 (가정) | 측정값 |
|---|---|---|
| `POST /api/v1/devices/{id}/reports` 처리량 | 1x 피크 530건/초, 10x 5,300건/초 | TBD |
| 같은 엔드포인트 p99 | TBD (목표: 수집 → 반영 p99 < 3초) | TBD |
| **수신 지연** `received_at - reported_at` 분포 | p99 < 3초 | TBD |
| `hikaricp.connections.pending` | 0 근처 | TBD |
| `location_reports` 증가 속도 | 하루 약 2,250만 행 (1x 가정) | TBD |
| WAL 생성량, 체크포인트 빈도 | 부하 전후 비교 | TBD |
| 다른 API(주변 조회, 대여)의 p99 | 위치 보고 부하에 끌려 올라가는지 | TBD |

**원인 좁히기**

1. 커넥션 풀 대기가 먼저 생기는지, DB CPU·디스크가 먼저 차는지 본다 (어느 쪽이 먼저 포화되는가).
2. 보고 한 건이 몇 개의 SQL을 실행하는지 센다 (`pg_stat_statements.calls`를 보고 수로 나눈다). 보고 저장 + 기기 갱신 + 대여 중이면 구역 판정 조회 + 명령 생성.
3. `devices` 테이블 dead tuple과 autovacuum 실행 빈도: 같은 행을 초당 수백 번 덮어쓴다.
4. `reported_at`이 뒤바뀌어 도착한 보고가 최신 위치를 덮었는지: 6.6 쿼리.

**재현 방법**: 시뮬레이터 기기 수와 보고 주기(주행 5초, 대기 60초)를 1x → 10x로 올린다. 통신 음영 후 몰아서 보내기(폭주), 순서 뒤바뀜(지연 랜덤화)도 켠다.

**캡처 체크리스트**
- [ ] 보고 처리량과 p99, 커넥션 풀 active·pending을 한 화면에
- [ ] 수신 지연(`received_at - reported_at`) 분포
- [ ] 다른 API 지연이 함께 오르는 모습
- [ ] `pg_stat_statements`에서 보고 경로 쿼리들의 `calls`, `total_exec_time`
- [ ] `devices`, `location_reports`의 `n_dead_tup`, 크기 증가

---

### P4. 지오펜싱 (위치 보고마다 구역 판정)

**증상**: 대여 중 기기의 보고가 대기 중 기기보다 눈에 띄게 느리다. 감속 명령이 늦게 나간다. 구역 경계에서 감속이 켜졌다 꺼졌다 반복된다.

**탐지 지표**

| 지표 | 기준값 (가정) | 측정값 |
|---|---|---|
| 보고 처리 시간: 대여 중 vs 대기 중 | 차이 = 구역 판정 비용 | TBD |
| 판정 후보 구역 수 분포 (bbox에 걸린 구역 수) | 커질수록 메모리 판정 증가 | TBD |
| 위치 수신 → 감속 명령 생성 시간 | < 1초 | TBD |
| 같은 기기의 감속 명령 반복 횟수 (경계 깜빡임) | 구역 변화 1회당 1건 | TBD |
| CPU 사용률, 할당 속도 | 구역·꼭짓점 수 증가에 따른 변화 | TBD |

**원인 좁히기**

1. CPU 프로파일(플레임 그래프)에서 `GeoPolygon.contains`, 다각형 JSON 파싱(`GeoPolygonConverter`), bbox 후보 조회가 차지하는 비율을 본다.
2. 후보 구역을 매 보고마다 DB에서 읽고 엔티티로 만들면, 판정보다 **읽기·파싱·객체 생성**이 더 클 수 있다. 할당 프로파일(JFR 할당 샘플)로 확인한다.
3. 경계 깜빡임은 명령 테이블에서 같은 기기·짧은 간격의 속도 제한 명령 연속을 센다.

**재현 방법**: 구역 수(10 → 1,000), 꼭짓점 수(4 → 200), 큰 운영 구역 하나(모든 점의 후보)를 바꿔 가며 대여 중 기기의 보고를 보낸다. 경계를 따라 GPS 오차(수~수십 m)를 섞은 경로를 시뮬레이터로 만든다.

**캡처 체크리스트**
- [ ] 대여 중 / 대기 중 보고 지연 비교
- [ ] CPU 플레임 그래프 (판정, 파싱, 조회 비율이 보이게)
- [ ] 구역 수·꼭짓점 수별 지연 그래프
- [ ] 경계 깜빡임 명령 목록

---

### P5. 요금 계산

요금은 성능보다 **틀린 금액**이 문제다. 지표보다 검증 쿼리와 테스트로 잡는다.

| 탐지 | 방법 | 측정값 |
|---|---|---|
| 요금 항목 합 ≠ 최종 금액 | 6.7 쿼리 | TBD |
| 결제 금액 ≠ 대여 최종 금액 | 6.7 쿼리 | TBD |
| 정책 변경 시각 전후 대여의 적용 정책 | 대여 시작 시점 정책 ID와 비교 | TBD |
| 심야 할증 경계 (기획 00~05시 vs 구현 22~06시 불일치, DIVE-08) | 경계 시각 대여 표본 확인 | TBD |

**캡처 체크리스트**
- [ ] 불일치 쿼리 결과 (0건이어야 함)
- [ ] 요금 상세 API 응답 예시 (경계 사례)

---

### P6. 운영 작업

| 지표 | 기준값 | 측정값 |
|---|---|---|
| 작업 생성 지연: 조건 충족 시각 → 작업 `created_at` | 1분 주기 + 실행 시간 | TBD |
| 중복 작업 (6.5) | 0건 | TBD |
| 작업 생성 배치 실행 시간 (`tasks.scheduled.execution`) | 주기(60초)보다 충분히 짧아야 함 | TBD |
| 배치 대상 조회의 `seq_scan` | 기기 수 증가에 따른 변화 (인덱스 없음, ADR-0009) | TBD |

**재현 방법**: 서버 2대를 띄우고 같은 DB를 보게 한다. 배터리 부족 기기를 대량으로 만든 뒤 중복 작업을 센다.

**캡처 체크리스트**
- [ ] 서버 1대 / 2대 중복 건수
- [ ] 배치 실행 시간 그래프 (기기 1x, 10x)
- [ ] 배치 조회 실행 계획

---

### 결제 (ADR-0005)

**증상**: 반납 후 결제가 늦다. 결제가 빠졌다. 같은 대여가 PG에 두 번 승인됐다. PG 장애 후 미납이 쌓인다.

| 지표 | 기준값 | 측정값 |
|---|---|---|
| 반납 → 결제 승인 시간 분포 (`rentals.ended_at` → `payments.approved_at`) | 대부분 수 초, 누락분은 1분+ | TBD |
| 상태별 결제 수 (`READY`, `IN_PROGRESS`, `UNKNOWN`) | `UNKNOWN`·장기 `IN_PROGRESS`가 쌓이지 않아야 함 | TBD |
| 결제 없는 종료 대여 (6.8) | 1분 넘은 것 0건 | TBD |
| 결제당 성공 승인 수 (6.9) | 1 이하 | TBD |
| `@Async` 실행기 대기열 | PG 지연 시 증가 → 회복 | TBD |
| PG 응답 시간, 결과 분포 | 서킷 열림 전후 | TBD |
| 서킷 상태 (`resilience4j.circuitbreaker.state`) | 열림·반열림 전환 시각 | TBD |

**재현 방법**: WireMock(또는 가짜 PG)으로 지연 30초, 5xx 반복, 응답 없음을 만든다. 반납을 연속으로 보내면서 서버를 강제 종료(`kill -9`)하고 다시 띄워 누락·중복을 센다 (ADR-0005 재검토 조건).

**PG가 느릴 때 반납과 상관없는 API까지 느려지면** ([DIAG-01](diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md), [EXP-02](experiments/EXP-02-pg-call-in-transaction.md)): uri별 응답 시간이 함께 뛰는지 → Hikari pending·active → 느린 요청 트레이스의 `connection` 스팬(`acquired` 이벤트까지의 대기) → `pg_stat_activity`의 `idle in transaction`과 트랜잭션 나이 → 스레드 덤프에서 커넥션을 쥔 스레드가 무엇을 기다리는지(Feign 소켓 읽기) 순서로 본다. 커밋 뒤에 커넥션만 쥐는 경우(AFTER_COMMIT 리스너 + 보류, OSIV)는 PostgreSQL에서 `idle`로 보여 `idle in transaction` 지표로는 잡히지 않는다. 이때는 트레이스의 `connection` 스팬이 `commit` 이벤트 뒤에도 이어지는지 본다.

**캡처 체크리스트**
- [ ] PG 지연 주입 중 실행기 대기열·결제 상태 분포 시계열
- [ ] 서킷 상태 전환 시점
- [ ] 강제 종료 실험 전후 6.8, 6.9 쿼리 결과

---

### 기기 명령 (ADR-0008)

| 지표 | 기준값 (가정) | 측정값 |
|---|---|---|
| 폴링 요청이 전체 API 요청에서 차지하는 비율 | ADR-0008 재검토 조건 | TBD |
| 잠금 해제 대기 시간 (`rentals.requested_at` → `started_at`) 분포 | 폴링 주기 + 기기 응답 | TBD |
| 명령 결과 분포 (성공, 실패, 시간 초과) | 시간 초과 비율 | TBD |
| `CONCURRENT_UPDATE` 409 (응답 vs 시간 초과 배치 경합) | 드묾 | TBD |

**캡처 체크리스트**
- [ ] 기기 수별 폴링 RPS와 API 전체 RPS
- [ ] 잠금 해제 대기 시간 히스토그램

---

### 추가 문제 (P10 ~ P15)

[문제 정의서 6장](01-problem-definition.md#6-추가로-볼-문제-p10--p15)에서 정의한 문제의 탐지 방법이다.

| 문제 | 증상 | 탐지 지표 | 원인 좁히기 | 캡처 |
|---|---|---|---|---|
| **P10 스케줄러·비동기 작업** | 명령 시간 초과 처리가 늦다, 예약이 늦게 풀린다, 새벽에 결제 대사가 멈춘다 | 작업별 `tasks.scheduled.execution` 시간과 실제 실행 간격, 명령 시간 초과 처리 지연(`expires_at` → 처리 시각) | 스레드 덤프에서 스케줄러 스레드 수와 이름. Spring 기본 스케줄러 풀 크기는 1이라 모든 `@Scheduled`가 한 스레드를 나눠 쓸 수 있다 (설정 확인 필요). 파기 배치(매일 03:30) 실행 중 5초 주기 작업이 밀리는지 | 작업별 실행 시간 타임라인, 스레드 덤프 |
| **P11 GPS·기기 데이터 품질과 위조** | 기기가 순간 이동한다, 요금·구역 판정이 이상하다, 등록 안 된 위치 보고 | 연속 보고 간 속도(거리 / 시간)가 물리적 한계(예: 40km/h)를 넘는 비율, `reported_at`이 미래이거나 너무 과거인 보고, 순서 뒤바뀐 보고 비율 (6.6) | 기기 보고 API는 지금 인증이 없다. 다른 기기 ID로 보고를 보내면 받아들이는지 확인 | 이상치 분포, 위조 보고 재현 결과 |
| **P12 데이터 수명주기** | 위치 보고 테이블이 계속 커진다, 파기 배치 시간에 API가 느려진다 | 테이블·인덱스 크기, 파기 배치 실행 시간과 삭제 행 수, 실행 중 WAL 생성량·락 대기·다른 API p99, 이후 `n_dead_tup`과 autovacuum | 대량 `DELETE`는 행마다 dead tuple과 WAL을 만든다. 한 트랜잭션으로 지우는지 나눠 지우는지 | 파기 배치 중 지표 한 화면, 삭제 전후 테이블 크기 |
| **P13 과부하 보호와 장애 격리** | 한 종류 요청(위치 보고 폭주)이 대여·결제까지 느리게 만든다, PG 장애가 반납 API로 번진다 | 엔드포인트별 p99의 동반 상승, 요청 스레드·커넥션 풀 포화, 오류율, 회복 시간(부하 제거 후 정상까지) | 어느 공유 자원(요청 스레드, 커넥션 풀, 실행기)에서 줄이 섰는지 USE로 확인 | 폭주 전·중·후 엔드포인트별 지연, 포화 패널 |
| **P14 스키마 변경과 무중단 배포** | 마이그레이션 중 API가 멈춘다, 배포 중 요청이 실패한다 | 마이그레이션 실행 시간, 실행 중 락 대기 세션 수, 배포 중 실패 요청 수 | `pg_locks`에서 `AccessExclusiveLock` 대기. 큰 테이블에 인덱스 생성·컬럼 변경 시 | 마이그레이션 중 락 대기 목록, 배포 중 오류율 |
| **P15 이상 이용·어뷰징** | 쿠폰이 한 사람에게 몰린다, 고장 신고 후 요금 면제가 반복된다 | 회원별 고장 신고 비율, 신고 직전 주행 시간 분포, 초대 보상 다계정 패턴 | [사용자 분석 계획](service/user-analytics.md) 5장 | 이상치 회원 분포 |

---

## 6. 정합성 감시 쿼리

"절대 일어나면 안 되는 상태"를 세는 쿼리다. 부하 실험마다 전후로 실행하고 결과를 캡처한다. 운영에서는 주기 실행해 지표(게이지)로 만들 수 있다. 상태 값은 현재 코드의 enum 기준이다.

### 6.1 한 기기에 진행 중 대여 2건 이상 (P2)

```sql
select device_id, count(*) as active_rentals
from rentals
where status in ('UNLOCKING', 'ACTIVE', 'PAUSED')
group by device_id
having count(*) > 1;
```

### 6.2 한 회원이 진행 중 대여 2건 이상 (P2)

```sql
select member_id, count(*) as active_rentals
from rentals
where status in ('UNLOCKING', 'ACTIVE', 'PAUSED')
group by member_id
having count(*) > 1;
```

### 6.3 쿠폰 선착순 초과 발급 (P2, DIVE-04)

```sql
select p.id, p.total_quantity, p.issued_count, count(c.id) as actual_coupons
from coupon_policies p
left join coupons c on c.policy_id = p.id
where p.total_quantity is not null
group by p.id, p.total_quantity, p.issued_count
having count(c.id) > p.total_quantity or count(c.id) <> p.issued_count;
```

### 6.4 기기 상태와 대여 상태 불일치

```sql
-- 진행 중 대여가 있는데 기기가 IN_USE가 아님
select r.id as rental_id, r.status as rental_status, d.id as device_id, d.status as device_status
from rentals r
join devices d on d.id = r.device_id
where r.status in ('ACTIVE', 'PAUSED') and d.status <> 'IN_USE';

-- 기기는 IN_USE인데 진행 중 대여가 없음
select d.id, d.status
from devices d
where d.status = 'IN_USE'
  and not exists (
      select 1 from rentals r
      where r.device_id = d.id and r.status in ('UNLOCKING', 'ACTIVE', 'PAUSED')
  );
```

### 6.5 같은 기기·같은 종류의 열린 운영 작업 중복 (P6)

```sql
select device_id, type, count(*)
from operation_tasks
where status in ('OPEN', 'ASSIGNED')
group by device_id, type
having count(*) > 1;
```

### 6.6 순서 뒤바뀐 위치 보고가 최신 위치를 덮었는가 (P3, P11)

```sql
-- 기기의 현재 보고 시각이 그 기기의 가장 늦은 보고 시각보다 과거면, 늦게 도착한 옛 보고가 덮어쓴 것
select d.id, d.last_reported_at, max(l.reported_at) as latest_report
from devices d
join location_reports l on l.device_id = d.id
group by d.id, d.last_reported_at
having d.last_reported_at < max(l.reported_at);
```

### 6.7 요금·결제 금액 불일치 (P5)

`fare_total = 잠금 해제 + 주행 + 야간 할증 − 이용권 할인 − 쿠폰 할인` (`Fare`), 결제는 `fare_total`로 한다.

```sql
-- 요금 항목 합과 합계가 다른 대여
select id, fare_unlock_fee, fare_ride_fee, fare_night_surcharge, fare_pass_discount, fare_discount, fare_total
from rentals
where fare_total is not null
  and fare_total <> fare_unlock_fee + fare_ride_fee + fare_night_surcharge - fare_pass_discount - fare_discount;

-- 할인이 할인 전 요금보다 크거나 음수인 대여
select id
from rentals
where fare_total is not null
  and (fare_pass_discount < 0 or fare_discount < 0 or fare_total < 0);

-- 결제 금액과 대여 합계가 다른 결제
select p.id, p.amount, r.id as rental_id, r.fare_total
from payments p
join rentals r on r.id = p.rental_id
where p.amount <> r.fare_total;
```

### 6.8 결제가 빠진 종료 대여 (결제, ADR-0005)

```sql
select r.id, r.ended_at
from rentals r
left join payments p on p.rental_id = r.id
where r.status = 'ENDED'
  and r.ended_at < now() - interval '2 minutes'
  and (p.id is null or p.status = 'READY');
```

### 6.9 결제 한 건에 PG 승인 성공 2회 이상 (이중 승인)

```sql
select payment_id, count(*) as succeeded_approvals
from pg_transactions
where type = 'APPROVAL' and status = 'SUCCEEDED'
group by payment_id
having count(*) > 1;
```

### 6.10 보낸 지 오래됐는데 결과를 모르는 PG 요청

```sql
select id, payment_id, type, status, requested_at
from pg_transactions
where status in ('REQUESTED', 'UNKNOWN')
  and requested_at < now() - interval '5 minutes';
```

---

## 7. 알림 규칙 초안

운영 환경을 가정한 초안이다. 기준값은 측정 후 조정한다.

| 알림 | 조건 (가정) | 왜 |
|---|---|---|
| 정합성 위반 | 6.1 ~ 6.5, 6.9 중 하나라도 1건 이상 | 돈·분쟁으로 직결. 즉시 확인 |
| 결제 적체 | `UNKNOWN` + 5분 넘은 `IN_PROGRESS` 합계 증가 추세 | PG 장애 또는 대사 배치 정지 |
| 커넥션 풀 포화 | `hikaricp.connections.pending > 0`이 1분 지속 | 전 API 지연의 전조. EXP-02 조건 A에서 반납 후 1초 만에 199 |
| 트랜잭션 안 외부 대기 | `idle in transaction` 트랜잭션 나이 > 5초 (`pg_stat_activity_max_tx_duration{state="idle in transaction"}`) | DB는 한가한데 앱이 트랜잭션을 연 채 기다린다 (EXP-02 조건 A에서 25초) |
| 주변 조회 SLO | p99 > 100ms가 5분 지속 | 이용자 첫 화면 |
| 스케줄 작업 지연 | 작업 실행 간격 > 주기 × 3 | P10 |
| 서킷 열림 | PG 서킷 OPEN | 결제가 미납으로 쌓이기 시작 |
| GC 멈춤 | 최대 멈춤 > 500ms 반복 | 지연 p99 튐 |
| 힙 기준선 상승 | GC 후 힙 사용량이 1시간 단위로 계속 증가 | 누수 의심 → 메모리 분석 가이드 |

---

## 8. 캡처 규칙

나중에 기록만 모아 글을 쓸 수 있도록 캡처마다 같은 정보를 남긴다.

캡처 도구: `tools/capture/capture.mjs` (Playwright). 절대 시간 범위로 Grafana 패널·Tempo 트레이스·Pyroscope 플레임 그래프를 찍고, 시간 구간·요소·좌표에 빨간 상자와 설명을 그린다. 설정 예: `experiments/exp02-pg-in-tx/shots.json`.

**저장 위치와 이름**

```
docs/assets/captures/phaseNN/<YYYYMMDD>-<문제>-<도구>-<내용>.png
예: docs/assets/captures/phase03/20261210-P1-grafana-nearby-p99-10x.png
    docs/assets/captures/phase03/20261210-P1-explain-nearby-10x.png
```

**캡처마다 함께 적을 것** (DIAG 또는 EXP 문서의 캡처 표에)

| 항목 | 예 |
|---|---|
| 시간 범위 | 14:02 ~ 14:12 (10분) |
| 부하 조건 | 기기 10만 대, 주변 조회 400 RPS, 위치 보고 5,300건/초 |
| 커밋 | `git rev-parse --short HEAD` |
| 무엇을 보라는 캡처인가 | "pending이 0 → 30으로 오르는 시점과 p99 상승 시점이 같다" |

**원칙**
- 그래프에는 **비교 대상**(전/후, 1x/10x, 대책 A/B)을 함께 담는다. 한 장만으로는 아무것도 증명하지 못한다.
- 축 단위와 시간 범위가 보이게 자른다.
- 개인정보(이름, 휴대폰, 카드 마스킹 값 포함)가 화면에 있으면 가리거나 찍지 않는다.
- 텍스트로 얻을 수 있는 결과(실행 계획, 쿼리 결과, 부하 도구 요약)는 이미지 대신 텍스트로도 남긴다. 검색과 비교가 쉽다.
- 진단 과정은 [진단 기록 템플릿](templates/diagnosis.md)으로 `docs/diagnosis/DIAG-NN-xxx.md`에 남긴다.
