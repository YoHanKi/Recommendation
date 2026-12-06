# 내가 기억하기 위한 otel-lgtm

## TL;DR

| 보고 싶은 것 | 어디서 | 무엇을 넣나 |
|---|---|---|
| 커넥션 풀이 찼나 | `Explore` → `Prometheus` | `hikaricp_connections_pending{job="whik-api-exp"}` |
| 느린 요청 하나 | `Explore` → `Tempo` → `TraceQL` | `{resource.service.name="whik-api-exp" && duration > 1s}` |
| 오류 로그와 그 요청 | `Explore` → `Loki` | 서비스 라벨 + 줄 필터, 로그 상세의 `Trace:` 링크 |
| 스레드가 기다린 곳 | `Explore` → `Pyroscope` | `wall` + `{service_name="whik-api-exp"}` |
| 두 구간 비교 | `Drilldown` → `Profiles` → `Diff flame graph` | Baseline·Comparison 시간 범위 |

[첫 글](https://velog.io/@dygks684/otel-lgtm-jvm-observability)에서는 OpenTelemetry와 `grafana/otel-lgtm`이 무엇인지 정리했고, [두 번째 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에서는 이 도구로 커넥션 풀 고갈을 추적했다. 이 글은 그때 쓴 화면을 어디서 열고, 무엇을 입력하고, 어떻게 읽는지 정리한 사용법이다.

화면은 두 번째 글의 조건 A(가짜 PG 승인 지연 25초, 반납 20건 동시)를 한 번 더 돌린 3분 구간이다. 2026-12-06 19:06:30~19:09:30이고, 반납 20건은 19:07:13에 들어갔다. 예시의 서비스 이름은 `whik-api-exp`, 커넥션 풀 이름은 `whik-main`이다. Grafana는 otel-lgtm 0.42.0에 들어 있는 13.3.2 기준이다.

## 첫 화면 — 어디서부터 누르면 될까?

### 메뉴 — Explore·Dashboards·Drilldown 고르기

![Grafana 왼쪽 메뉴](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-grafana-menu.png)

빨간 상자는 위에서부터 `Dashboards`, `Explore`, 펼친 `Drilldown`의 하위 메뉴다. 이 글은 이 세 곳만 쓴다. `Drilldown` 옆 화살표를 누르면 `Metrics`·`Logs`·`Traces`·`Profiles`가 펼쳐진다.

| 메뉴 | 언제 쓰나 |
|---|---|
| `Explore` | 쿼리를 직접 쓴다. 데이터 소스(Prometheus, Tempo, Loki, Pyroscope)를 골라 한 화면에서 조회한다. 이 글은 대부분 여기서 한다 |
| `Dashboards` | 만들어 둔 패널 여러 개를 한 번에 본다 |
| `Drilldown` | 쿼리 없이 클릭으로 둘러본다. 이 글에서는 프로파일 비교(`Diff flame graph`)에만 쓴다 |

### 시간 범위 — 절대 시간으로 고정하기

![시간 범위 입력](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-grafana-timepicker.png)

① 오른쪽 위 시간 범위 버튼(`Last 1 hour`)을 누르고 ② `From`에 시작 시각, ③ `To`에 끝 시각을 넣은 뒤 ④ `Apply time range`를 누른다.

기본값은 `Last 1 hour` 같은 상대 범위다. 상대 범위는 지금 시각을 기준으로 움직여서, 오늘 본 장애 구간을 내일 열면 범위 밖에 있다. 장애를 볼 때는 `2026-12-06 19:06:30`처럼 절대 시각을 넣는다. 입력한 범위는 URL에 들어가서, 주소를 공유하면 같은 구간이 열린다.

화면에 `No data`가 나오면 시간 범위부터 본다. 앱을 내려도 지난 데이터는 남아 있어서, 데이터가 있는 구간을 고르면 다시 보인다. 지금 시각을 보는데 비어 있으면 앱이 떠 있는지 확인한다.

## 지표 — 커넥션 풀 상태는 어디서 볼까?

### Explore — 데이터 소스 고르기

![Explore에서 Prometheus 고르기](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-datasource.png)

① `Explore`를 누르고 ② 위쪽 데이터 소스 선택 상자를 열어 ③ `Prometheus`를 고른다.

처음 열면 `-- Grafana --`(테스트용 랜덤 데이터)가 골라져 있다. 지표는 `Prometheus`, 트레이스는 `Tempo`, 로그는 `Loki`, 프로파일은 `Pyroscope`를 고른다.

### Metrics browser — 지표 이름과 라벨 찾기

![Metrics browser](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-metrics-browser.png)

① `Code` 모드에서 ② `Metrics browser`를 열고, ③ 지표 목록에서 `hikaricp_connections_pending`을 고른 뒤 ④ 라벨 `job`·`pool`과 ⑤ 값 `whik-main`·`whik-api-exp`를 골라 ⑥ `Use query`를 누른다.

지표 목록은 위 검색창에 `hikaricp_connections_p`처럼 이름 일부를 치면 걸러진다. 지표를 고르면 그 지표에 붙은 라벨만 남는다. 이 지표에는 `job`, `pool`, `service_name`이 붙어 있었다. `4. Resulting selector`에 완성된 쿼리가 보이고, `Use query`를 누르면 쿼리 입력창에 들어간다.

Prometheus에 저장된 지표 이름은 코드의 Micrometer 이름과 다르다. OTLP로 내보낸 지표는 저장될 때 점이 밑줄로 바뀌고 단위가 붙는다. `hikaricp.connections.acquire`는 `hikaricp_connections_acquire_milliseconds_bucket`이 된다. 이름은 추측하지 말고 여기서 찾는다.

### Builder — 클릭으로 쿼리 만들기

![Builder 모드](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-builder.png)

① `Builder` 모드로 바꾸고 ② `Metric`에서 지표를, ③ `Label filters`에서 라벨과 값을 고른 뒤 ④ `Run query`를 누른다.

같은 쿼리를 클릭으로 만드는 모드다. 아래 회색 줄에 만들어진 PromQL이 보인다. `+ Operations`로 `rate`, `sum by` 같은 함수도 고를 수 있다. 쿼리를 붙여 넣거나 고칠 때는 `Code`, 처음 보는 지표를 둘러볼 때는 `Builder`가 편하다.

### Min step — 1초 단위로 보기

쿼리를 실행했는데 그래프가 이렇게 나올 때가 있다.

![Step auto일 때](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-step-auto.png)

위 상자는 쿼리 옵션 요약의 `Step: auto`, 아래 상자는 그 결과 그래프다. 3분 구간에 점이 3개뿐이라, 대기 요청이 199 근처에서 50초쯤 머문 구간이 삼각형 하나로 그려졌다.

`Step: auto`면 데이터 소스에 설정된 수집 간격(이 환경은 60초)보다 촘촘하게 조회하지 않는다. 이 앱은 지표를 1초마다 내보내므로 간격을 직접 낮춘다.

![Min step 1s](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-min-step.png)

① `Options`를 펼쳐 `Min step`에 `1s`를 넣고 ② `Run query`를 누른다. ③은 그래프에 마우스를 올린 시각의 값, ④는 범례다.

이제 19:07:15쯤 0에서 190 근처로 올라 19:08:09에 0으로 떨어진다. 19:07:42에는 199였다. 범례의 시계열 하나는 라벨 조합 하나다. 위 쿼리는 `job`과 `pool`을 모두 정해서 시계열이 하나뿐이다.

### 범례 — 여러 시계열 읽기

![sum by와 범례](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-prom-legend.png)

①은 상태별로 더한 쿼리 `sum by (state) (jvm_threads_states{job="whik-api-exp"})`, ②는 상태별 범례다.

`sum by (state)`는 `state` 라벨 값마다 더해서 상태별 시계열을 만든다. 범례 이름은 `Options`의 `Legend`에 `{{state}}`를 넣어 라벨 값만 남겼다. 범례 이름을 누르면 그 시계열만 남고, 한 번 더 누르면 돌아온다.

반납 직후 빨간 선(timed-waiting)은 30 안팎에서 220 근처로 오르고, 파란 선(runnable)은 대부분 20 아래에 머문다(최대 23). 스레드는 늘었지만 대부분 무언가를 기다린다.

### PromQL — 자주 쓰는 쿼리 골라 쓰기

모두 이 구간에서 실행해 값을 확인한 쿼리다. 오른쪽 열은 이 구간의 최대값이다.

| 보려는 것 | PromQL | 이 구간 값 |
|---|---|---|
| 커넥션 사용 중 | `hikaricp_connections_active{job="whik-api-exp", pool="whik-main"}` | 10 |
| 커넥션 남음 | `hikaricp_connections_idle{job="whik-api-exp", pool="whik-main"}` | 10 (평소) → 0 |
| 커넥션 대기 요청 | `hikaricp_connections_pending{job="whik-api-exp", pool="whik-main"}` | 199 |
| 풀 크기 | `hikaricp_connections_max{job="whik-api-exp", pool="whik-main"}` | 10 |
| 획득 시간 초과 (누적) | `hikaricp_connections_timeout_total{job="whik-api-exp", pool="whik-main"}` | 6 |
| 커넥션 획득 시간 p99 | `histogram_quantile(0.99, sum by (le) (rate(hikaricp_connections_acquire_milliseconds_bucket{job="whik-api-exp"}[1m])))` | 28.7초 |
| Tomcat 요청 스레드 | `tomcat_threads_busy{job="whik-api-exp"}`, `tomcat_threads_config_max{job="whik-api-exp"}` | 200 / 200 |
| URI별 응답 시간 p99 | `histogram_quantile(0.99, sum by (le, uri) (rate(http_server_requests_milliseconds_bucket{job="whik-api-exp", uri!~"/actuator.*"}[1m])))` | 주변 조회 30.4초 |
| URI별 5xx 비율 | `sum by (uri) (rate(http_server_requests_milliseconds_count{job="whik-api-exp", outcome="SERVER_ERROR"}[1m])) / sum by (uri) (rate(http_server_requests_milliseconds_count{job="whik-api-exp"}[1m]))` | 주변 조회 0.0144 (1.4%) |
| PG(Feign) 호출 p99 | `histogram_quantile(0.99, sum by (le, http_url) (rate(http_client_requests_milliseconds_bucket{job="whik-api-exp", clientName=~".*TossPaymentsClient"}[1m])))` | 승인 URL 28.6초 |
| JVM 스레드 상태 | `sum by (state) (jvm_threads_states{job="whik-api-exp"})` | timed-waiting 229 |
| 힙 사용량 | `sum by (id) (jvm_memory_used_bytes{job="whik-api-exp", area="heap"})` | G1 Old Gen 170,393,600B |
| GC 멈춤 최대 | `max by (gc) (jvm_gc_pause_max_milliseconds{job="whik-api-exp"})` | G1 Young 85ms |
| 트랜잭션을 연 채 쉬는 세션 | `sum(pg_stat_activity_count{datname="whik_exp", state="idle in transaction"})` | 10 |
| 가장 오래 열린 트랜잭션 (초) | `max by (state) (pg_stat_activity_max_tx_duration{datname="whik_exp"})` | idle in transaction 24.9 |
| 락 | `sum by (mode) (pg_locks_count{datname="whik_exp"})` | accesssharelock 316 |

몇 가지는 쿼리 모양을 알아야 값이 맞게 나온다.

- `*_bucket`은 히스토그램이다. `rate`로 초당 증가량을 구하고 `sum by (le)`로 묶은 뒤 `histogram_quantile`에 넣어야 p99가 나온다.
- `rate`의 창(`[1m]`)이 길면 짧게 튄 값이 평균에 묻힌다. 같은 획득 시간 p99가 `[1m]`에서는 최대 28.7초, `[5s]`에서는 34.3초였다. 대시보드는 1초 데이터에 맞춰 `[5s]`를 쓴다.
- `pg_stat_activity_count{state="idle in transaction"}`만 실행하면 시계열이 3개 나온다. postgres-exporter가 `wait_event` 같은 라벨을 더 붙이기 때문이다. `sum`으로 묶어야 세션 수가 된다.
- 앱 지표는 `job`(서비스 이름)으로, PostgreSQL 지표는 `datname`(DB 이름)으로 거른다. PostgreSQL 지표의 `job`은 `postgres`다.

## 대시보드 — 만들어 둔 패널은 어떻게 읽을까?

### 목록 — 폴더에서 대시보드 열기

![대시보드 목록](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-dash-list.png)

① `Dashboards`를 누르고 ② 폴더(`whik`)를 펼쳐 ③ `EXP-02 커넥션 풀 고갈`을 연다.

otel-lgtm에는 `JVM Overview (OpenTelemetry)`, `RED Metrics (classic histogram)` 같은 기본 대시보드도 들어 있다. 여기서는 커넥션 풀 고갈을 보려고 직접 만든 대시보드를 쓴다.

### 패널 — 변수·시간 범위·범례 표 읽기

![대시보드 첫 화면](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-dash-overview.png)

①은 변수(`앱(job)`, `DB`), ②는 시간 범위, ③은 범례 표의 값 열이고, 첫 패널 안의 상자는 반납 20건부터 약 55초 구간이다.

변수를 바꾸면 모든 패널의 쿼리가 따라 바뀐다. 범례 표의 `Max`는 화면 구간의 최대값, `Last *`는 마지막 값이다. 장애가 끝난 뒤 열면 `Last *`는 0이라서 `Max`를 본다. 첫 패널에서 pending의 `Max`가 199다.

17개 패널 중 먼저 볼 패널은 아래와 같다.

| 패널 | 볼 것 |
|---|---|
| Hikari 커넥션 (active / idle / pending / max) | active가 max에 붙고 pending이 0보다 크면 요청이 커넥션을 기다린다 |
| 커넥션 획득 시간 (max / p99) | `connectionTimeout`(30초) 가까이 오르면 획득 시간 초과가 난다 |
| Tomcat 요청 스레드 (busy / max) | busy가 max(200)에 붙으면 새 요청은 Tomcat 큐에서 기다린다 |
| HTTP 응답 시간 p99 / max (uri별) | 어느 API가 느려졌나. 커넥션 풀 고갈이면 DB를 쓰는 API가 함께 느려진다 |
| PostgreSQL 세션 상태 | `idle in transaction`이 오래 이어지면 트랜잭션을 연 채 DB 밖의 무언가를 기다린다 |
| JVM 스레드 상태 | timed-waiting이 늘고 runnable이 그대로면 스레드가 일하지 않고 기다린다 |

### 패널 메뉴 — 패널의 PromQL 가져오기

패널이 어떤 쿼리로 그려졌는지 보면 Explore에서 쓸 PromQL을 그대로 가져올 수 있다.

![패널 메뉴](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-dash-panel-menu.png)

① 패널 제목에 마우스를 올리면 오른쪽 위에 메뉴(⋮)가 나오고, 여기서 ② `Edit`이나 ③ `Explore`를 고른다.

`Explore`는 패널의 쿼리 4개를 Explore로 옮긴다. `$job` 같은 변수는 값으로 채워지고 `Min step`(1s)도 그대로 넘어간다.

![패널 편집 화면](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-dash-panel-edit.png)

①은 쿼리 A의 PromQL, ②는 쿼리 옵션 요약(`Legend`, `Step`), ③은 `Back` 버튼이다.

`Edit`에서는 쿼리 4개(A~D)가 차례로 보인다. `$job`은 위쪽 변수 값(`whik-api-exp`)으로 바뀌어 실행된다. `Query options`의 `Interval = 1s`가 패널 전체의 최소 간격이다. 보기만 했다면 `Back`으로 돌아가고, 고쳤다면 `Discard`로 버린다.

## 트레이스 — 느린 요청 하나는 어떻게 찾을까?

### Search — 조건을 골라 트레이스 찾기

![Tempo Search](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-tempo-search.png)

데이터 소스 `Tempo`에서 ① `Search`를 고르고 ② `Service Name`에 `whik-api-exp`, ③ `Duration`에 `trace` `>` `20s`를 넣은 뒤 ④ `Run query`를 누르면 ⑤ 결과 표에 Trace ID가 나온다.

고른 조건은 바로 아래에 TraceQL로 바뀌어 보인다. `Duration` 앞의 `trace`는 트레이스 전체 길이(`traceDuration`), `span`은 스팬 하나의 길이(`duration`)다. 결과 표는 시작 시각이 늦은 순이고 기본 20건이다. `Search Options`의 `Limit`으로 늘린다. Trace ID를 누르면 트레이스가 열린다.

### TraceQL — 쿼리로 트레이스 찾기

![TraceQL](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-tempo-traceql.png)

① `TraceQL`을 고르고 ② 쿼리를 넣은 뒤 ③ `Run query`를 누른다.

조건은 `&&`로 잇는다. 아래는 이 구간에서 실행해 결과가 나온 쿼리다.

| 찾는 것 | TraceQL |
|---|---|
| 1초 넘는 스팬이 있는 트레이스 | `{resource.service.name="whik-api-exp" && duration > 1s}` |
| 40초 넘은 반납 요청 | `{resource.service.name="whik-api-exp" && name=~"http post /experiments.*" && duration > 40s}` |
| 트레이스 전체가 20초 넘는 것 | `{resource.service.name="whik-api-exp" && traceDuration > 20s}` |

`resource.`이 붙은 것은 서비스 단위 속성이고, `name`·`duration`처럼 접두어가 없는 것은 스팬 자체의 값이다. HTTP 서버 스팬 이름은 `http post /experiments/rentals/{rentalId}/return`처럼 소문자 메서드 + URI 템플릿이라서 정규식 `=~`으로 거르면 편하다.

### 워터폴 — 스팬 순서와 길이 읽기

결과 표에서 50.78초 걸린 반납 요청을 열었다.

![반납 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-tempo-trace.png)

①은 맨 위 HTTP 서버 스팬, ②는 그 아래 `connection` 스팬, ③은 눌러서 속성을 펼친 SQL 스팬(`query`), ④는 그 속성의 `jdbc.query[0]`, ⑤는 Feign 스팬 `HTTP POST`, ⑥은 `Related logs` 버튼이다.

왼쪽은 스팬 이름과 길이, 오른쪽은 시간 축 위의 막대다. 들여쓰기가 부모-자식 관계다.

- `connection` 스팬(50.78초)은 커넥션 획득 요청부터 반환까지다. 막대 위 세로 표시(`acquired` 이벤트)가 커넥션을 실제로 얻은 시각이다. 이 요청은 약 25.7초에 커넥션을 얻었고, 그 앞은 커넥션을 기다린 시간이다.
- `query` 스팬은 모두 1ms 미만이다. 쿼리가 느린 요청이 아니다.
- `HTTP POST`(25.02초)가 `connection` 안에 있다. 커넥션을 잡은 채 PG 응답을 기다렸다. 이 구조가 왜 풀을 고갈시키는지는 [두 번째 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에서 다뤘다.
- SQL 스팬의 `jdbc.query[0]`에는 SQL이 바인드 값 없이 `?`로 남는다.

`Related logs`는 이 트레이스 ID로 Loki를 검색한다. 반대로 로그에서 트레이스로 가는 방법은 다음 절에 있다.

## 로그 — 오류 로그에서 요청으로 어떻게 넘어갈까?

### Label browser — 서비스 고르기

![Loki Label browser](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-loki-label-browser.png)

데이터 소스 `Loki`에서 `Label browser`를 열고 ① 라벨 `service_name`, ② 값 `whik-api-exp`를 고른 뒤 ③ `Show logs`를 누른다.

이 환경의 Loki 라벨은 `service_name` 하나여서 처음부터 골라져 있다. 로그 레벨이나 `trace_id`는 라벨이 아니라 로그 줄에 붙은 메타데이터(structured metadata)로 들어가서 여기에 나오지 않는다.

### LogQL — 문자열로 로그 거르기

![LogQL 실행과 로그 상세](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-loki-query.png)

① LogQL을 넣어 실행하고, ② 로그 줄 왼쪽 메뉴(⋮)에서 `Show log details`를 열면 ③ `Links`에 `Trace:` 링크가 있다.

쿼리는 `{service_name="whik-api-exp"} |= "Connection is not available"`이다. 앞의 `{…}`가 라벨 선택자, 뒤의 `|=`가 '이 문자열이 들어간 줄'만 고르는 줄 필터다. 이 구간에서 6줄이 나왔고, `Logs volume`을 보면 19:07:43~19:07:48에 몰려 있다.

자주 쓴 LogQL은 아래와 같다. 모두 이 구간에서 결과가 나왔다.

- 문자열이 들어간 줄: `{service_name="whik-api-exp"} |= "Connection is not available"`
- 트레이스 하나의 로그: `{service_name="whik-api-exp"} | trace_id="<트레이스 ID>"` (`Related logs`가 만드는 쿼리와 같은 모양)
- 레벨별 줄 수: `sum by (detected_level) (count_over_time({service_name="whik-api-exp"}[1m]))`

### trace_id — 로그에서 트레이스로 넘어가기

![로그에서 트레이스로](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-loki-split.png)

①은 누른 로그 줄, ②는 오른쪽에 열린 같은 요청의 트레이스(`connection` 스팬)다.

`Trace:` 링크를 누르면 화면이 둘로 나뉘고 오른쪽에 Tempo 트레이스가 열린다. 이 로그는 위치 보고 요청에서 나왔다. `connection` 스팬 하나가 30초 동안 이어지다 오류로 끝났다. 커넥션을 30초 기다리다 획득 시간 초과가 났다.

## 프로파일 — 스레드가 어디서 시간을 썼는지 어떻게 볼까?

### 프로파일 종류 — wall과 process_cpu 고르기

![프로파일 종류 고르기](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-pyro-type.png)

데이터 소스 `Pyroscope`에서 ① `Select profile type`을 열고 ② 왼쪽 목록의 `wall`, 오른쪽의 `wall`을 차례로 고른다. 번호 없는 `process_cpu` 상자는 비교용으로 표시했다.

이 앱이 보내는 종류는 `process_cpu`, `wall`, `block`, `mutex`였다. `process_cpu`는 CPU를 쓴 시간만, `wall`은 기다린 시간까지 센다. 커넥션 풀 고갈처럼 스레드가 기다리기만 하는 문제는 `wall`에서 보인다(이유는 [첫 글](https://velog.io/@dygks684/otel-lgtm-jvm-observability)에 정리했다). `memory`는 할당 프로파일을 켰을 때만 이 앱에서 나온다. 목록의 `goroutines` 같은 종류는 이 앱이 아니라 Pyroscope 자신이 보낸 프로파일이다.

### 플레임 그래프 — 함수별 시간 읽기

![wall 플레임 그래프](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-pyro-flame.png)

①은 프로파일 종류(`wall-wall`), ②는 라벨 선택자, ③은 함수 이름 검색, ④는 표의 `Self`·`Total`, ⑤는 플레임 그래프다.

시간 범위는 반납 시각부터 60초(19:07:13~19:08:13)로 좁혔다. 라벨 선택자는 `{service_name="whik-api-exp", run="20261206-190608-A"}`다. 실행마다 `run` 라벨을 붙여 두어 한 실행만 골랐다.

- 표의 `Self`는 그 함수 안에서 직접 보낸 시간, `Total`은 그 함수가 부른 함수까지 합친 시간이다.
- 플레임 그래프는 맨 위가 `total`이고, 아래로 내려갈수록 호출 깊이가 깊어진다. 막대 폭이 시간이다. 넓은 막대를 따라 내려가면 시간을 쓴 경로가 나온다.
- 모든 스레드의 시간을 더하므로 60초 구간이어도 몇 시간이 나온다. 이 구간 합계는 4.00시간이었다.

검색창에 `ConcurrentBag.borrow`를 넣었다. HikariCP가 커넥션을 빌려주는 메서드이고, 빈 커넥션이 없으면 여기서 기다린다. `Total`이 2.34시간으로 전체 4.00시간의 절반이 넘는다. `Self`가 0인 건 실제 대기가 그 아래에서 부른 대기 메서드에서 일어나서다.

### Diff flame graph — 두 구간 비교하기

정상 실행과 장애 실행을 비교할 때는 `Drilldown` → `Profiles`를 쓴다.

![Diff flame graph](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-guide-pyro-diff.png)

① `Diff flame graph` 탭에서 `Service`와 `Profile type`(`wall/wall`)을 고르고, ② `Baseline`과 ③ `Comparison`의 시간 범위를 정한 뒤 ④ 함수를 검색한다.

Baseline은 정상 코드(D) 실행, Comparison은 풀 고갈(A) 실행이다. 두 시계열 그래프에서 각각 마우스로 끌어 비교 구간을 고른다. 여기서는 둘 다 반납 후 60초를 골랐다.

표에는 함수마다 두 구간에서 차지한 비율과 차이가 나온다. `ConcurrentBag.borrow`는 Baseline 0%, Comparison 58.5%라서 `Diff`가 `new`다. 정상 실행에서는 이 메서드에서 기다린 시간이 없었다. 오른쪽 플레임 그래프는 Comparison에서 늘어난 부분이 빨강, 줄어든 부분이 초록이다.

## 순서 — 장애가 나면 무엇부터 볼까?

두 번째 글에서 커넥션 풀 고갈을 추적한 순서를 이 글의 화면으로 바꾸면 이렇다.

1. 증상 — 대시보드 `HTTP 응답 시간 p99 / max (uri별)`에서 어느 API가 언제부터 느려졌는지 본다. 그 구간을 절대 시간으로 고정한다.
2. 자원 — 같은 구간에서 Hikari pending, Tomcat busy, PostgreSQL `idle in transaction`을 본다. pending이 0보다 크면 커넥션이 모자란다.
3. 트레이스 — TraceQL로 느린 요청을 찾아 연다. `connection` 스팬이 길고 SQL 스팬이 짧으면 쿼리가 아니라 커넥션을 기다린 요청이다. `connection` 안에 외부 호출(`HTTP POST`)이 있는지 본다.
4. 로그 — `Connection is not available` 같은 오류 로그를 찾고, `Trace:` 링크로 그 요청의 트레이스를 연다.
5. 프로파일 — `wall`에서 스레드가 기다린 메서드를 찾고, 정상 구간과 `Diff flame graph`로 비교한다.

한 화면으로 끝내지 말고, 지표에서 '무언가를 기다린다'를 확인한 뒤 트레이스와 프로파일로 '어디서 기다리나'까지 좁혀 간다.

## 정리

- 시간 범위는 절대 시각으로 고정하고, Prometheus 그래프에 점이 몇 개뿐이면 `Min step`부터 본다.
- 지표 이름은 Metrics browser에서 찾는다. 대시보드 패널의 쿼리는 패널 메뉴의 `Edit`·`Explore`로 가져온다.
- 트레이스는 `connection` 스팬과 그 안의 자식 스팬 순서를 본다.
- 로그와 트레이스는 `trace_id` 링크와 `Related logs`로 서로 오간다.
- 프로파일은 `wall`로 보고, 정상 구간과 `Diff flame graph`로 비교한다.

## 한계

- 화면 수치는 조건 A를 한 번 더 돌린 실행 하나(`20261206-190608-A`)에서 나왔다. 두 번째 글의 결과 표(3회 중앙값)와 숫자가 조금 다르다. 예를 들어 획득 시간 초과는 이 실행에서 6건, 결과 표에서는 8건(7~9)이다.
- Grafana 13.3.2 기준이다. 버전이 바뀌면 메뉴 이름과 위치가 다를 수 있다.
- `Drilldown`의 `Metrics`·`Logs`·`Traces`는 이 글에서 다루지 않았다.

이전 글: [otel과 lgtm (feat. OpenTelemetry, grafana/otel-lgtm)](https://velog.io/@dygks684/otel-lgtm-jvm-observability), [트랜잭션 안의 외부 API 호출은 커넥션 풀을 어떻게 고갈시킬까 (feat. HikariCP)](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)
