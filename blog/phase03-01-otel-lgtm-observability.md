# otel과 lgtm (feat. OpenTelemetry, grafana/otel-lgtm)

## TL;DR

| 질문 | 답 |
|---|---|
| 무엇을 붙였나 | 앱: `spring-boot-starter-opentelemetry` + Logback OTel 어펜더 + `feign-micrometer` + `datasource-micrometer`. 로컬: `grafana/otel-lgtm:0.42.0` 컨테이너 하나 + postgres-exporter + Pyroscope 자바 에이전트 |
| 무엇이 보이나 | Hikari 대기 요청 0 → 199, 커넥션을 요청해서 돌려줄 때까지를 그린 `connection` 스팬, 바인드 값 없는 SQL, 로그에서 트레이스로 한 번에 이동, 스레드가 기다린 시간까지 세는 wall 프로파일 |
| 어떤 객체가 쌓이나 | Pyroscope 할당 프로파일은 '할당한 메서드'만 보여 준다. 클래스별 개수는 `jcmd` 히스토그램·Glowroot, 누가 붙잡고 있나는 힙 덤프 + MAT. 풀 고갈 중 늘어난 힙은 부하가 끝나자 반납 전 크기로 돌아왔다 (113.8 → 149.8 → 114.2MB). 누수가 아니라 적체였다 |
| 조심할 것 | 관측 도구가 결과를 바꾼다(히스토그램을 켠 정상 코드의 주변 조회 p99 8.3ms → 102.7ms). Glowroot는 기본 설정으로 JDBC 바인드 값을 기록하고, 꺼도 빌링키가 든 PG URL이 남는다 |

이 글은 관측 도구를 고르고, 붙이고, 써 본 기록이다. 이 도구로 실제 장애(PG 지연 → 커넥션 풀 고갈)를 재현한 이야기는 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에 따로 적었다.

## 발단 — 커넥션 풀은 어떻게 확인할까?

가장 단순한 서버에서 볼 수 있는 건 콘솔 로그뿐이다. 로그는 무슨 일이 있었는지는 알려 주지만, 커넥션 몇 개가 쓰이고 몇 개의 요청이 기다리는지, 요청 하나가 25초 중 어디서 시간을 썼는지는 알려 주지 않는다. 결국 개발자가 궁금한 건 아래와 같다.

| 보고 싶은 것 | 필요한 것 |
|---|---|
| 커넥션 풀·요청 스레드·JVM·PostgreSQL 상태 | 지표 (Hikari 대기, Tomcat 스레드, GC, `pg_stat_activity`) |
| 요청 하나가 어디서 시간을 썼나 | 분산 트레이스 (HTTP → 커넥션 → SQL → PG 호출) |
| 오류 로그에서 그 요청으로 | trace_id가 붙은 로그 |
| 스레드가 어디서 기다리나 | 프로파일 (CPU를 쓴 시간만이 아니라 기다린 시간까지) |

## OpenTelemetry와 LGTM, 무엇일까?

### OpenTelemetry는 만드는 쪽과 받는 쪽 사이의 약속이다

OpenTelemetry(OTel)는 도구라기보다 표준이다. 앱이 텔레메트리(지표, 트레이스, 로그)를 어떤 모양으로 만들고 어떤 프로토콜로 내보낼지를 벤더와 상관없이 정해 둔 CNCF 프로젝트다. 몇 개 레이어로 나뉜다.

| 레이어 | 하는 일 |
|---|---|
| API | 코드에서 스팬·지표·로그를 만드는 인터페이스 |
| SDK | API의 구현. 샘플링, 묶어 보내기, 내보내기 |
| OTLP | 내보낼 때 쓰는 프로토콜. gRPC는 4317, HTTP는 4318 포트가 관례다 |
| Collector | 텔레메트리를 받아서(receivers) 가공하고(processors) 백엔드로 보내는(exporters) 중계 서버 |

OTel이 정하지 않는 것도 있다. 받은 걸 어디에 저장하고 어떻게 보여 줄지는 백엔드 몫이다. 그래서 앱은 OTLP로만 내보내고, 받는 쪽은 Grafana 스택이든 상용 APM이든 바꿔 끼울 수 있다. 이 '바꿔 끼울 수 있다'가 OTel을 쓰는 이유의 대부분이다. 나중에 운영 환경에서 백엔드를 바꿔도 앱 코드는 그대로 둘 수 있다.

### LGTM은 받는 쪽 넷, 여기에 하나 더

LGTM은 Grafana Labs의 오픈소스 관측 스택 머리글자다. Loki(로그), Grafana(화면), Tempo(트레이스), Mimir(지표). 코드 리뷰의 그 LGTM과 글자가 같다.

`grafana/otel-lgtm`은 이걸 컨테이너 하나에 담은 이미지다. 맨 앞의 OTel Collector가 OTLP를 받아 지표는 Prometheus(이 이미지에서는 Mimir 대신 Prometheus를 쓴다), 트레이스는 Tempo, 로그는 Loki로 나눠 보낸다. 프로파일을 받는 Pyroscope와, 이 넷을 한 화면에서 조회하는 Grafana도 같이 들어 있다.

이 프로젝트에서 붙인 그림은 이렇다.

```
 api (Spring Boot 4.2, JDK 25)                 grafana/otel-lgtm (one container)
 +-------------------------------+           +-----------------------------------------+
 | metrics  : Micrometer         |--+        |                                         |
 | traces   : Micrometer Tracing |--+  OTLP  |  OTel Collector --+--> Prometheus :9090 |
 |            -> OTel SDK        |  +------->|  :4318            +--> Tempo      :3200 |
 | logs     : Logback ->         |--+        |      ^            +--> Loki             |
 |            OTel appender      |           |      |                                  |
 |                               |           |      +------- scrape every 1s ----------+---- postgres-exporter :9187
 | profiles : Pyroscope agent    |---------->|  Pyroscope :4040                        |
 +-------------------------------+   HTTP    |                                         |
                                             |  Grafana :3000  (one UI over all four)  |
                                             +-----------------------------------------+
```

PostgreSQL 상태(`pg_stat_activity`의 상태별 세션 수, 락, 가장 긴 트랜잭션)는 앱이 아니라 DB에서 가져와야 해서 postgres-exporter를 따로 띄우고, lgtm 안의 수집기가 1초마다 긁어 가게 했다. 이미지 기본 수집기 설정에 이 수집 하나만 더했다.

```yaml
# infra/observability/otelcol-config.yaml (이미지 기본값 + 아래 receiver 하나)
receivers:
  prometheus/postgres:
    config:
      scrape_configs:
        - job_name: "postgres"
          scrape_interval: 1s
          static_configs:
            - targets: ["postgres-exporter:9187"]
service:
  pipelines:
    metrics:
      receivers: [otlp, prometheus/collector, prometheus/postgres]
```

Pyroscope 자바 에이전트는 수집기를 거치지 않고 Pyroscope(4040)에 바로 보낸다.


## 어떤 걸 볼 수 있을까? — 같은 요청을 네 개의 화면으로

여기부터는 붙인 도구로 실제로 무엇이 보이는지다. 정상일 때의 화면과, 다음 글에서 재현한 장애(가짜 PG 승인 지연 25초 + 반납 20건 동시 → 커넥션 풀 고갈, 조건 A) 한가운데의 화면을 섞었다.

### 지표 — PromQL 한 줄이면 풀 안이 보인다

![Explore에서 Hikari 대기 요청 조회](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-prometheus-explore-hikari.png)

위쪽 빨간 상자가 PromQL `hikaricp_connections_pending{job="whik-api-exp"}`, 아래 상자가 1초 간격으로 그린 결과다. 0에 붙어 있던 선이 반납 20건과 함께 수직으로 뛰어 50초 가까이 200 근처에 머물다가 0으로 떨어진다.

커넥션을 기다리는 요청 수가 최대 199까지 올랐다 ([EXP-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/experiments/EXP-02-pg-call-in-transaction.md)). 로그로는 '느리다'만 알았을 일이 숫자 하나로 보인다. 범례를 보면 라벨은 `job`, `pool`, `service_name` 셋이다. 풀 이름을 `whik-main`으로 붙여 둔 덕에 풀이 여럿이 돼도 구분된다. 대시보드 패널을 만들기 전에는 늘 Explore에서 이렇게 질의부터 해 봤다. 자주 쓴 이름은 이렇다 (Prometheus에 들어온 이름 기준).

| 보려는 것 | Prometheus 이름 |
|---|---|
| 커넥션 사용·대기·시간 초과 | `hikaricp_connections_active`, `hikaricp_connections_pending`, `hikaricp_connections_timeout_total` |
| 커넥션 획득 시간 | `hikaricp_connections_acquire_milliseconds_bucket` |
| 요청 스레드 | `tomcat_threads_busy`, `tomcat_threads_config_max` |
| API 지연 | `http_server_requests_milliseconds_bucket` (`uri`, `status`) |
| PG 호출 | `http_client_requests_milliseconds_bucket` (`clientName`) |
| JVM | `jvm_threads_states`, `jvm_memory_used_bytes`, `jvm_gc_pause_milliseconds_bucket` |
| PostgreSQL | `pg_stat_activity_count` (`state`), `pg_stat_activity_max_tx_duration`, `pg_locks_count` |

### 트레이스 — `connection` 스팬이 주인공이다

정상일 때 주변 조회 하나다.

![정상 주변 조회 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-tempo-trace-nearby.png)

맨 위 상자가 HTTP 서버 스팬(2.55ms), 그 아래 상자가 `connection` 스팬(1.66ms, 커넥션을 받아서 돌려줄 때까지), 그 안 상자가 SQL `query` 스팬이다.

요청 2.55ms 중 커넥션을 쥔 게 1.66ms, 쿼리는 그 안의 350µs다. 평소에는 `connection`과 `query`가 비슷한 자리에 비슷한 길이로 있다. 장애 때는 둘이 극단적으로 벌어진다. 다음 글에서 본 26.3초짜리 주변 조회는 `connection` 스팬이 26.3초 내내 이어지고 실제 쿼리는 1ms도 안 됐다. 쿼리가 느린 게 아니라 커넥션을 못 받았다는 게 스팬 길이만으로 갈린다.

트랜잭션과 외부 호출의 경계도 보인다. 카드 등록은 PG에서 빌링키를 받아 저장하는 요청이다.

![카드 등록 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-tempo-trace-card-registration.png)

위에서부터 첫 트랜잭션 구간의 `connection`(1.91ms), PG 빌링키 발급 Feign 스팬 `HTTP POST`(3.65ms), 두 번째 트랜잭션 구간의 `connection`(8.22ms)이다. 아래 상자는 SQL 스팬 속성으로, `insert into payment_methods (...) values (?,?,...)`처럼 바인드 값 없이 자리표시자만 남았다.

Feign 스팬이 두 `connection` 스팬 사이에 끼어 있다. PG를 부르는 동안 커넥션을 쥐고 있지 않다는 게 코드를 읽지 않고 그림으로 확인된다. 이 그림이 무너져서 `HTTP POST`가 `connection` 안으로 들어가면, 그게 다음 글의 장애다. 트레이스 하나만 열면 PG 호출이 트랜잭션 밖에 있는지 확인할 수 있다는 것, SQL 스팬을 붙인 가장 큰 이유가 이거였다. 오른쪽 속성의 `Library Name: org.springframework.boot 4.2.0`과 `telemetry.sdk.name: opentelemetry`를 보면 스팬은 Spring이 만들고 OTel SDK가 내보낸다.

### 로그 — trace_id 한 번 클릭

![로그에서 트레이스로](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-loki-log-trace-link.png)

맨 위 상자가 LogQL(서비스 라벨 + 문자열 필터), 가운데 상자가 Hikari 획득 시간 초과 로그 한 줄, 아래 상자가 그 로그에 붙은 trace_id 링크다. 누르면 Tempo에서 그 요청의 트레이스가 열린다.

로그 줄은 `whik-main - Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=198)`이다. 풀 이름, 기다린 시간, 그 순간의 풀 상태가 한 줄에 다 있다. 여기서 trace_id를 누르면 이 요청이 30초 동안 어디 있었는지로 바로 넘어간다. 시각을 맞춰 가며 로그와 트레이스를 대조할 필요가 없다. 요청 안에서 찍힌 로그에는 trace_id·span_id가 붙고, 그 ID가 Tempo 트레이스와 같은 것도 확인했다. 왼쪽 필드의 `thread_name`은 어펜더의 `captureExperimentalAttributes` 덕이다. 이 로그는 `http-nio-8080-exec-181`, Tomcat 요청 스레드에서 나왔다.

### 프로파일 — CPU만 보면 장애가 안 보인다

Pyroscope는 자바 에이전트(2.9.2, async-profiler 4.5 내장)로 붙였다. `-javaagent`로 붙지만 바이트코드를 고치지 않고 표본을 뜨는 방식이다.

```dockerfile
# infra/experiment/Dockerfile
FROM eclipse-temurin:25.0.5.1_2-jdk-noble
ADD --checksum=sha256:ad738199... \
    https://github.com/grafana/pyroscope-java/releases/download/v2.9.2/pyroscope.jar /opt/pyroscope/pyroscope.jar
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-javaagent:/opt/pyroscope/pyroscope.jar", "-jar", "/app/app.jar"]
```

```yaml
# compose.yaml, 실험 앱(api-exp)
PYROSCOPE_PROFILER_EVENT: wall   # 스레드가 CPU를 쓰든 기다리든 시간을 센다
PYROSCOPE_PROFILER_LOCK: 10ms    # 10ms 이상 락 대기도 함께
PYROSCOPE_UPLOAD_INTERVAL: 10s
PYROSCOPE_LABELS: variant=${EXP_VARIANT:-D},osiv=${EXP_OSIV:-false},run=${EXP_RUN_ID:-manual}
```

JDK 25는 에이전트가 async-profiler 네이티브 라이브러리를 읽을 때 "restricted method" 경고를 내서 `--enable-native-access=ALL-UNNAMED`를 붙였다. 라벨에 실험 조건과 실행 ID를 넣어 두면 Pyroscope에서 조건별로 골라 볼 수 있다.

실험 앱을 Windows의 bootRun이 아니라 리눅스 컨테이너로 띄운 이유가 여기 있다. 벽시계(wall) 프로파일은 리눅스·macOS만 공식 지원한다. 그리고 이번 장애에는 wall이 꼭 필요했다.

![CPU 플레임 그래프](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-pyroscope-flame-cpu.png)

CPU 프로파일이다. 왼쪽 상자가 함수별 CPU 시간 표, 오른쪽 맨 위 상자가 플레임 그래프(막대 폭이 CPU 시간, 아래로 갈수록 호출 깊이)이고, 그래프 안 왼쪽 상자가 JIT 컴파일(C2), 오른쪽 큰 상자가 요청 처리(Tomcat → Spring → Hibernate)다.

CPU 프로파일은 CPU를 누가 태우는지를 보여 준다. 그런데 커넥션 풀이 고갈되면 요청 스레드 대부분이 `ConcurrentBag.borrow`에 파킹돼 CPU를 거의 쓰지 않는다. 실제로 막혀 있는 동안 앱 CPU는 2코어 기준 200% 중 5~35%였다 ([DIAG-01](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)). CPU 플레임 그래프는 이 장애를 한가한 서버로 그린다. wall 프로파일은 기다린 시간도 센다. 같은 장애를 wall로 보면 반납 후 60초 동안 커넥션 대기가 2.63시간, PG 호출이 7.70분으로 화면을 덮는다(모든 스레드의 합). 그 캡처는 다음 글에 있다.

### 장애 한가운데의 대시보드

![장애 중 JVM 스레드 상태](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-jvm-threads-A.png)

EXP-02 대시보드의 JVM 스레드 상태 패널이다. 빨간 상자(반납 20건부터 약 55초) 안에서 빨간 선 timed-waiting이 200 위로 뛰고, 파란 선 runnable은 바닥에서 거의 움직이지 않는다.

스레드는 200개 넘게 살아 있는데 일하는 건 한 줌이다. 앞의 CPU 이야기를 지표로 본 그림이다. 화면마다 보이는 깊이가 다르다. 지표는 '무언가를 기다리고 있다'까지, 트레이스는 '무엇을 기다리나'(커넥션)까지, 스레드 덤프와 wall 프로파일은 '코드 어디서'(`ConcurrentBag.borrow`)까지 알려 준다. 화면 하나로는 원인이 안 나오고 넷을 겹쳐야 나온다. 이 순서대로 장애를 따라간 기록이 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)이다.

## 어떤 객체가 쌓이는지도 볼 수 있을까?

Datadog이나 WhaTap 같은 상용 APM은 어떤 객체가 쌓이는지 실시간으로 보여 준다. 오픈소스 도구로도 이걸 볼 수 있는지 확인해 봤다.

먼저 질문을 둘로 나눠야 한다.

| 질문 | 도구가 답하는 방식 |
|---|---|
| 무엇을 많이 할당하나 (할당 속도) | 할당을 표본으로 떠서 어느 코드가 할당했는지 보여 준다 |
| 무엇이 살아남아 쌓이나 (보유) | 살아 있는 객체를 세서 클래스별 개수와 누가 붙잡고 있는지 보여 준다 |

요청마다 큰 배열을 만들고 바로 버리는 코드는 할당 순위에서는 1등이지만 보유 쪽에서는 보이지 않는다. 누수는 보유 쪽 질문이다. 둘을 섞으면 도구를 잘못 고르게 된다.

메모리 관측 도구는 측정 결과를 바꿀 수 있다. 그래서 아래 실행은 모두 공식 측정과 따로 돌렸다([DIAG-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)).

### Old Gen은 왜 안 내려올까?

Prometheus JVM 지표부터 봤다. A는 풀 고갈 조건의 공식 측정 3회, D는 같은 부하를 정상 코드에 건 결과다.

| 지표 | 반납 전 30초 | 고갈 56초 | 회복 뒤 60초 | D |
|---|---|---|---|---|
| G1 Old Gen 사용량 최대 | 121.5~123MB | 165~172.5MB | 161.7~169MB | 123 → 143~145 → 141~143MB |
| Old로 승격된 양 | 14.5~16.5MB | 42.5~51MB | 0~0.4MB | 20.8~23.6MB (고갈 구간) |
| GC 멈춤 최대 | 15~17ms | 29~85ms | 11~14ms | 7~21ms |

장애가 끝났는데도 Old Gen이 내려오지 않는다. 그래프만 보면 누수처럼 보인다.

하지만 G1은 Old 점유율이 기준(IHOP)을 넘어야 동시 마킹과 혼합 GC를 시작한다. 회복 뒤 승격이 0에 가깝다는 건 새로 Old로 넘어가는 객체가 없다는 뜻이다. Old가 줄지 않는 이유는 두 가지일 수 있다. 객체가 아직 살아 있거나, 죽었지만 아직 수거되지 않았거나. 지표로는 둘을 구분할 수 없다. 살아 있는 객체를 직접 세야 한다.

### Pyroscope 할당 프로파일로 클래스가 보일까?

Pyroscope가 이미 붙어 있어서 할당 프로파일부터 켰다. 에이전트 설정 두 줄이면 된다.

```yaml
PYROSCOPE_PROFILER_ALLOC: 512k   # 약 512KB 할당마다 표본 하나
PYROSCOPE_ALLOC_LIVE: "true"     # 내보낼 때 아직 수거되지 않은 표본만 따로 남긴다
```

![조건 A의 할당 프로파일](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-A.png)

A(풀 고갈)에서 반납 후 60초 동안의 할당 프로파일이다. 1위(빨간 상자) `java/lang/reflect/Method.copy`는 할당한 메서드이고, 할당된 클래스가 아니다. 2위는 SQL 스팬 계측(datasource-micrometer 안의 datasource-proxy)이 컨텍스트 객체를 만드는 곳이다.

![조건 D의 할당 프로파일](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-D.png)

같은 부하를 건 D(정상 코드)다. 1·2위가 A와 같고 플레임 그래프 모양도 거의 같다.

기대한 건 `byte[]` 몇 MB, `Request` 몇 개 같은 클래스 목록이었다. 그런데 맨 끝 프레임은 `Method.copy`라는 메서드다.

이유는 변환 과정에 있다. async-profiler는 할당 이벤트에 클래스를 기록하고, 자기 플레임 그래프에서는 그 클래스를 맨 끝 프레임으로 그린다. 그런데 Pyroscope가 이 데이터를 변환할 때 쓰는 Grafana `jfr-parser`는 스택만 쓰고 클래스 필드는 쓰지 않는다. 같은 시간의 JFR `allocation-by-class`에서는 클래스(`java.lang.reflect.Method`)가 보인다.

A와 D의 모양이 거의 같다는 것도 볼 만하다. 두 조건 모두 요청 처리가 73~86%, OTel 내보내기가 10~14%였다. 차이는 모양이 아니라 양에서 났다.

- A: 반납 전 30초 512MB → 고갈 앞 30초 156.5MB → 뒤 30초 1,318.5MB
- D: 823~927MB로 일정

A는 막혀 있는 동안 할당할 일이 없다가, 풀린 뒤 밀린 요청을 한꺼번에 처리했다.

live 프로파일은 결과가 더 이상했다.

![조건 A의 live 프로파일](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-live-A.png)

고갈 중 '아직 살아 있는 할당 표본' 1위(빨간 상자)는 `io/pyroscope/vendor/okio/Segment.<init>`이다. Pyroscope 에이전트가 프로파일을 올릴 때 쓰는 버퍼다.

쌓이는 객체를 찾으려 했는데 1위가 Pyroscope 에이전트 자신이었다. live는 '프로파일 세션이 끝날 때까지 수거되지 않은 표본'이다. 그런데 Pyroscope 에이전트는 10초마다 프로파일러를 멈추고, 내보낸 뒤 다시 시작한다(v2.9.2 소스). 그래서 live에 남는 건 '지난 10초 안에 할당돼 아직 수거되지 않은 것'뿐이다. 고갈 내내 붙잡혀 있던 오래된 객체는 다음 세션에서 빠진다. 내보내기 직전에 만든 업로드 버퍼가 1위인 것도 이 때문이다. 구간별 표본 수는 225~86,805로 차이가 컸다(원인 미확인).

Datadog Live Heap도 원리는 비슷하다. 둘 다 JVMTI `SampledObjectAlloc`으로 할당 표본을 받고, 약한 참조로 그 객체가 아직 살아 있는지 추적한다. Datadog 문서에는 원리 설명이 없어서 소스로 확인했다. 차이는 세션 길이에 있는 것으로 보이지만, Datadog이 표본을 세션을 넘겨 계속 추적하는지는 확인하지 못했다.

정리하면 Pyroscope 할당 프로파일은 '어느 코드가 할당을 많이 하나'를 보는 도구다. '무엇이 쌓이나'는 다른 도구로 봐야 한다.

### 살아 있는 객체는 어떻게 셀까? — jcmd 히스토그램

가장 확실한 건 JDK에 들어 있는 `jcmd`다. `jcmd <pid> GC.class_histogram`은 Full GC를 요청한 뒤 살아 있는 객체를 클래스별로 센다. `-all`을 주면 GC 없이 수거 전 객체까지 센다. 여기서는 '무엇이 붙잡혀 있나'가 궁금해서 기본값을 썼다. 반납 시각을 기준으로 정해진 초마다 찍었다.

```bash
EXP_HISTO=-5,5,20,40,90,140 experiments/exp02-pg-in-tx/run.sh A   # 반납 기준 초마다 jcmd GC.class_histogram
node experiments/exp02-pg-in-tx/histo-diff.mjs <run>               # 많이 늘어난 클래스 표
```

결과는 아래와 같다. 원본 텍스트는 [histogram-A](https://github.com/YoHanKi/Recommendation/blob/main/experiments/exp02-pg-in-tx/results/memory/histogram-A-20261206-171542.txt), [histogram-D](https://github.com/YoHanKi/Recommendation/blob/main/experiments/exp02-pg-in-tx/results/memory/histogram-D-20261206-171952.txt)에 있다. 힙 합계의 A 값은 힙 덤프를 뜬 실행에서 가져왔다.

| 클래스 | 무엇인가 | A (풀 고갈) | D (정상 코드) |
|---|---|---|---|
| (힙 합계) | 살아 있는 객체 전체 | 113.8MB → 149.8MB(+90초, 부하 중) → 114.2MB(+140초, 부하 끝) | 114.4 → 133.9 → 98.9MB |
| `NioEndpoint$NioSocketWrapper` | 열린 연결 | 935 → 1,969(+20초) → 2,020(+40초) | 960 → 1,980(+20초) → 0(+140초) |
| `Http11Processor`, `Request` | 처리 중 요청 | 3 → 200 | 22·24에서 멈춤 |
| `TaskThread` | 요청 스레드 | 12 → 202 | - |
| `char[]` | 요청 처리 문자 버퍼 | 0.45 → 6.9MB | - |
| `LinkedBlockingQueue$Node` | Tomcat 작업 큐의 칸 | 5 → 573(+20초) → 984(+40초) → 5 | - |
| `NioEndpoint$SocketProcessor` | 스레드를 기다리는 요청 | 1 → 768 → 1,179 → 0 | - |
| `LinkedTransferQueue$DualNode` | Hikari에서 커넥션을 기다리는 칸 | 7 → 197 → 6 | - |

부하가 끝나자 A의 살아 있는 힙은 반납 전 크기로 돌아왔다. 늘어난 객체는 모두 상한이 있는 설정값에 묶여 있었다.

- 처리 중 요청과 요청 스레드는 `server.tomcat.threads.max`(200)에서 멈췄다.
- 처리기(Processor)는 요청이 끝난 뒤에도 Tomcat 처리기 캐시(기본 200)에 남는다. 그래서 +140초에도 200개지만, 그 이상 늘지 않는다.
- 대기 칸은 개수는 많아도 하나가 수십 바이트다.

눈에 띄는 건 열린 연결이다. D에서도 A와 똑같이 2,000개 가까이 늘었다. 이 숫자는 뒤의 MAT에서 다시 나온다.

이 방법에는 비용이 있다. 찍을 때마다 Full GC가 139~164ms 걸렸다. 이 멈춤이 측정 결과를 바꾼다는 건 뒤의 표에서 볼 수 있다.

### 장애 중에 바로 볼 수는 없을까? — Glowroot

jcmd는 정확하지만, 찍어 두고 나중에 봐야 한다. 장애 중에 화면으로 바로 보려고 Glowroot를 붙였다. 에이전트 하나에 웹 UI가 들어 있는 오픈소스 APM이다. `-javaagent:/opt/glowroot/glowroot.jar` 하나로 붙고, UI는 4000 포트에서 열린다.

최신 정식 릴리스 0.14.8은 Boot 4.2·Spring 7·JDK 25에서 문제없이 떴다. 기동 시간은 11.3~12.8초에서 15.4~16.5초로 늘었다.

![반납 25초 전 힙 히스토그램](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-before-A.png)

반납 25초 전의 JVM → Heap histogram 화면이다. `byte[]`(빨간 상자)가 56.3MB(56,270,720바이트)다.

![반납 15초 뒤 힙 히스토그램](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-peak-A.png)

반납 15초 뒤 같은 화면이다. `byte[]`(위 상자)가 93.2MB로 늘었고, 요청 처리기의 문자 버퍼인 `char[]`(아래 상자)가 7.3MB로 상위에 올라왔다.

반납 전 `byte[]` 56.3MB는 jcmd로 본 다른 실행의 31.5MB보다 크다. Glowroot 에이전트도 힙을 쓰기 때문으로 보인다. 서로 다른 실행을 비교한 것이라 추정이다.

필터 칸에 클래스 이름 일부를 넣으면 그 클래스만 볼 수 있다.

![Tomcat 클래스만 걸러 본 힙 히스토그램](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-tomcat-peak-A.png)

`org.apache.`로 거른 화면이다. 위 상자가 열린 연결(`NioSocketWrapper` 1,960개), 아래 상자가 스레드를 기다리며 작업 큐에 들어 있는 요청(`SocketProcessor` 758개)이다.

![Queue로 걸러 본 힙 히스토그램](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-queue-peak-A.png)

`Queue`로 거른 화면이다. 위 상자가 Tomcat 작업 큐의 칸(`LinkedBlockingQueue$Node` 794개), 아래 상자가 Hikari에서 커넥션을 기다리는 칸(`LinkedTransferQueue$DualNode` 197개)이다.

실행은 다르지만, Hikari 대기 칸 197개는 앞에서 Prometheus로 본 대기 요청 최대 199와 거의 같다. 지표에서 본 '199개가 기다린다'를 힙에서는 대기 칸 개수로 다시 확인한 것이다.

Tomcat 작업 큐의 794칸은 지표에는 없던 숫자다. 다음 글에서 k6가 본 최악 지연(45.5초)이 서버 지표(30초)보다 15초 긴 이유를 Tomcat 작업 큐 대기로 추정했다. 큐 길이를 내보내는 지표가 없어서 직접 재지는 못했는데, 힙에서는 그 큐가 보였다.

Glowroot에서 가장 쓸모 있었던 건 장애 중에도 UI가 응답한다는 점이다. 요청 스레드 200개가 모두 막힌 반납 +15초에도 히스토그램과 스레드 덤프를 열 수 있었다. Glowroot UI는 Tomcat이 아니라 자체 Netty 서버에서 돌기 때문이다. 반면 actuator 스레드 덤프는 서비스와 같은 Tomcat 요청 스레드를 쓴다. 그래서 +20초에 요청한 덤프가 51.8초에 찍혔다. 진단 도구가 서비스와 같은 요청 스레드를 쓰면, 장애 중에는 그 도구도 함께 막힌다.

![장애 중 Glowroot 스레드 덤프](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-thread-dump-peak-A.png)

장애 중에 연 Glowroot 스레드 덤프다. 실행 중인 트랜잭션(`/experiments/rentals/18/return`)과 그 스레드를 짝지어 보여 준다. 스택은 `feign.SynchronousMethodHandler`를 거쳐, PG 응답을 기다리는 소켓 읽기(`NioSocketImpl.timedRead`)에 있다.

트랜잭션 화면은 요청 시간을 타이머별로 나눠 보여 준다.

![반납 트랜잭션의 시간 분해](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-transaction-return-A.png)

반납 트랜잭션의 1분 집계다. 위 상자가 PG 호출(`http client`, 25,006ms), 아래 상자가 커넥션 획득 대기(`jdbc get connection`, 12,572ms)다. SQL을 실제로 실행한 시간은 그 아래에 있는 수십 ms뿐이다.

반납 평균 37.6초가 PG 25.0초와 커넥션 대기 12.6초로 나뉜다. 같은 화면에서 주변 조회는 평균 2.09초 중 2.08초가 `jdbc get connection`이었다. 트레이스의 `connection` 스팬은 요청 하나씩 보여 주고, Glowroot는 엔드포인트별 평균으로 보여 준다.

### Glowroot는 기본으로 무엇을 기록할까?

Glowroot는 기본 설정으로 JDBC 바인드 값을 모두 기록한다(`captureBindParametersIncludes: [".*"]`). 요청 파라미터도 비밀번호·토큰 같은 몇 가지만 가리고 모두 기록한다(`captureRequestParameters: ["*"]`). 이 서버의 바인드 값에는 개인정보 암호문, 블라인드 인덱스, 빌링키가 들어간다. 그래서 설정 파일로 둘 다 껐다.

```json
// infra/experiment/glowroot/config.json
{
  "plugins": [
    { "id": "jdbc", "properties": { "captureBindParametersIncludes": [] } },
    { "id": "jakartaservlet", "properties": { "captureRequestParameters": [] } },
    { "id": "servlet", "properties": { "captureRequestParameters": [] } }
  ]
}
```

그런데 껐는데도 남는 게 있었다.

- 느린 트레이스 상세의 `Request query string`: 주변 조회의 `lat=…&lng=…`, 즉 이용자 위치
- HTTP 클라이언트 항목: PG 호출의 전체 URL `POST http://wiremock-pg:8080/v1/billing/<빌링키>`

빌링키가 URL에 그대로 찍힌 걸 봤을 때의 반응이다.

![입틀막](https://velog.velcdn.com/images/dygks684/post/324f7bb3-b00c-4742-8437-4008bd623300/image.png)

feign-micrometer는 트레이스에 값이 채워지기 전의 템플릿 URL(`/v1/billing/{billingKey}`)을 남긴다. 반면 Glowroot 에이전트는 값이 채워진 실제 URL을 기록한다. 두 플러그인 설정(`glowroot.plugins.json`)을 찾아봤지만 이걸 끄는 속성은 찾지 못했다.

실험 값은 가짜(`bk_exp_…`, 서울시청 좌표)였고, 이 화면은 캡처하지 않았다. 운영에서 쓰려면 플러그인을 확장하거나 다른 수집 방법이 필요하다. 에이전트 방식 APM을 붙인다면 기본 설정이 무엇을 기록하는지부터 확인해야 한다.

### 누가 붙잡고 있을까? — 힙 덤프 + MAT

히스토그램은 개수만 보여 준다. 누가 붙잡고 있는지는 힙 덤프를 떠서 Eclipse MAT로 봐야 한다. 반납 +20초 무렵 `jcmd GC.heap_dump`로 250MB 덤프를 떴고, 그동안 앱이 1.735초 멈췄다.

MAT는 GUI 도구지만 리눅스 컨테이너에서 headless로 돌렸다. MAT 1.17.0은 Java 21 이상이 필요하다. 파싱에 1분 24초가 걸렸고, 결과는 HTML 리포트로 나온다. OQL도 명령줄에서 실행할 수 있다.

```bash
experiments/exp02-pg-in-tx/mat.sh <run>/heap-return+20s.hprof     # Leak Suspects, System Overview, Top Components
experiments/exp02-pg-in-tx/mat.sh <덤프> '-command=oql "SELECT q.count.value FROM org.apache.tomcat.util.threads.TaskQueue q"' org.eclipse.mat.api:query
```

![MAT Leak Suspects](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-mat-exp02-suspects-A.png)

위 상자는 덤프 시점의 살아 있는 힙 122.9MB다(덤프는 Full GC 뒤에 뜬다). 아래 상자가 Problem Suspect 1이다. `NioEndpoint$NioSocketWrapper` 1,996개가 34.3MB, 살아 있는 힙의 26.6%를 차지한다.

Tomcat 소켓 래퍼 2,000개가 힙의 4분의 1이다. 리포트 제목도 'Leak Suspects'라서, 장애 중에 연결이 쌓여 풀리지 않는 Tomcat 소켓 누수처럼 보인다. 그런데 이 숫자는 어디서 본 적이 있다.

![의심의 눈초리](https://velog.velcdn.com/images/dygks684/post/c9bfc516-f86d-4484-9460-4bc468a9f6fa/image.png)

연결은 1,996개이고, 연결당 `byte[]`가 약 16.5KB(7,190개, 32.9MB)다. k6는 시나리오마다 VU 1,000개를 미리 만들고, VU마다 keep-alive 연결을 하나씩 연다. 주변 조회와 위치 보고 두 시나리오면 2,000개 남짓이다. 앞의 jcmd 히스토그램에서도 D(정상 코드)의 `NioSocketWrapper`가 960에서 2,000 가까이 똑같이 늘었다가, 부하가 끝나자 0이 됐다.

누수가 아니라 부하 도구가 열어 둔 연결이었다. D와 비교하지 않았다면 'Tomcat 소켓 누수'로 잘못 결론 냈을 것이다. 연결 수에는 상한도 있다(`server.tomcat.max-connections`, Boot 4.2 기본 8,192). Leak Suspects는 가장 큰 덩어리를 보여 줄 뿐이다. 그게 누수인지는 비교 대상이 있어야 판단할 수 있다.

![MAT Top-Level Dominator Classes](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-mat-exp02-dominator-A.png)

Top-Level Dominator Classes 화면이다. 맨 위 상자가 연결 1,996개(34.3MB, 26.6%), 가운데 두 상자가 처리 중 요청 200개(`Response`, `Request`), 맨 아래 상자가 요청 스레드 202개(`TaskThread`)다.

A에서만 늘어난 건 여기 있다. 처리 중 요청 200개의 `Request`·`Response`·입출력 버퍼를 합쳐 약 12.5MB(요청당 약 62KB)이고, 요청 스레드가 202개다.

OQL로 몇 가지를 더 셌다.

- Tomcat 작업 큐(`TaskQueue`)의 `count`: 594. 이 큐가 쥔 메모리는 28,776바이트
- Hikari `ConcurrentBag`의 `waiters`: 191
- OTel 스팬 배치 큐(`BatchSpanProcessor`): 8,896바이트. 막힌 요청은 스팬이 끝나지 않아서 큐에 들어가지도 않는다.

기다리는 요청은 많았지만, 대기 칸 하나하나는 가벼웠다.

### JFR로는 클래스가 보일까?

JDK에 기본으로 들어 있는 JFR(`jcmd JFR.start settings=profile path-to-gc-roots=true`)도 켰다. JDK 25의 `jfr view`로 표를 바로 뽑을 수 있다.

```bash
docker run --rm -v "$(pwd -W)/<run>:/r" eclipse-temurin:25.0.5.1_2-jdk-noble jfr view allocation-by-class /r/exp02.jfr
```

- `allocation-by-class` 1위는 `java.lang.reflect.Method`(12.37%)다. Pyroscope에서 `Method.copy`라는 메서드로만 보이던 할당의 클래스가 여기서 보인다.
- `allocation-by-thread` 1위는 OTel 스팬을 내보내는 `BatchSpanProcessor_WorkerThread-1`(9.50%)이다. 관측에 드는 비용도 할당 상위에 오른다.
- `memory-leaks-by-class`(OldObjectSample 기반)의 누수 후보는 `Http11Processor`, `MessageBytes`, `char[]`, `SocketBufferHandler`다. 고갈 중에 만든 Tomcat 처리기와 버퍼로, MAT와 같은 결론이다.

다만 GC 루트 경로는 `path-to-gc-roots=true`를 줬는데도 `N/A`로 나왔다(원인 미확인).

### 누수가 아니라 적체였다

풀 고갈 동안 힙에서 늘어난 건 세 가지였다([DIAG-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)).

| 무엇 | 크기 | 개수를 정하는 것 |
|---|---|---|
| 열린 연결마다의 소켓 버퍼 | 연결당 약 16.5KB, 1,996개 34.3MB | 연결 수. 이번에는 k6 VU 수가 정했고 A·D가 같다. 상한 `max-connections` 8,192 |
| 처리 중 요청의 처리기·버퍼 + 요청 스레드 | 약 12.5MB + 스레드 202개 | `threads.max` 200 |
| 기다리는 요청의 칸 (Tomcat 작업 큐, Hikari 대기) | 594~984칸, 191칸. 합쳐서 수십 KB | Tomcat 큐는 기본 상한이 `Integer.MAX_VALUE`라 실제로는 연결 수가 정한다 |

부하가 끝나자 살아 있는 힙은 113.8MB → 149.8MB → 114.2MB로, 반납 전 크기로 돌아왔다.

Old Gen 그래프가 내려오지 않은 이유는 이렇게 본다. 고갈 중 오래 살아남은 요청 객체가 Old로 승격됐고(42.5~51MB), 그 뒤 G1이 Old를 수거할 조건이 오지 않았다. 이 객체들은 Full GC를 강제한 히스토그램에서는 빠진다. G1 로그로 직접 확인하지는 않았다(추정).

메모리는 응답 시간이 길어진 만큼 늘었다. 도착률이 같을 때 응답이 길어지면 동시에 처리 중인 요청이 늘어난다(리틀의 법칙). 누수는 원인이 사라져도 계속 늘고, 적체는 원인이 사라지면 줄어든다. 이번에는 줄었다.

확인하지 못한 것도 있다. 요청 스레드가 12 → 202개로 늘면서 생긴 스레드 스택은 힙 밖에 있어서 어느 도구에도 나오지 않았다. NMT를 켜야 볼 수 있는데 켜지 않았다(미확인).

### 관측 도구는 결과를 얼마나 바꿀까?

도구를 하나씩 켠 실행을 공식 측정과 비교했다([DIAG-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)). 도구를 켠 실행은 각 1회다.

| 켠 것 | 조건 | 반납 p50 | 주변 조회 p99 | 획득 시간 초과 | 판단 |
|---|---|---|---|---|---|
| 없음 (공식 3회) | A | 25.0s | 43.8s | 8 (7~9) | 기준 |
| 히스토그램 5번 + JFR | A | 25.0s | 39.4s | 0 | 달라짐. Full GC가 대기 순서를 바꾼 것으로 추정 |
| Glowroot | A | 25.0s | 44.3s | 8 | 장애 양상은 같음 |
| 없음 (공식 3회) | D | 23ms | 8.3ms | 0 | 기준 |
| Pyroscope alloc 512k + live | D | 57ms | 13.0ms | 0 | 달라짐. 짧은 요청 지연이 1.5~2.5배 |
| 히스토그램 6번 | D | 20ms | 102.7ms | 0 | 달라짐. Full GC(139~164ms)가 p99에 그대로 나온다 |
| Glowroot | D | 39ms | 9.0ms | 0 | 쓰기 요청이 1.6배 안팎 느려짐 |

수십 초짜리 장애는 관측 도구를 켜도 그대로 보인다. A는 무엇을 켜도 주변 조회 p99가 40초 안팎이었다. 하지만 정상 경로의 ms 단위 지연은 달라진다. 히스토그램을 켠 D의 주변 조회 p99는 8.3ms에서 102.7ms가 됐다.

그래서 메모리 관측을 켠 실행은 관찰용으로만 쓰고, 공식 수치에는 섞지 않았다. 한 실행에 도구를 모두 켜지 않고 도구별로 실행을 나눈 것도 같은 이유다. 모두 켜면 어떤 도구가 결과를 바꿨는지 구분할 수 없다.

### 그래서 무엇으로 볼까?

| 알고 싶은 것 | 도구 | 비용 |
|---|---|---|
| 힙이 늘고 있나, GC가 힘든가 | Prometheus JVM 지표 | 거의 없음 |
| 어느 코드가 할당을 많이 하나 | Pyroscope alloc (클래스는 JFR `allocation-by-class`) | 짧은 요청 지연이 늘 수 있다 |
| 지금 어떤 클래스가 몇 개 살아 있나 | `jcmd GC.class_histogram` 시계열, Glowroot 힙 히스토그램 | 볼 때마다 Full GC |
| 누가 붙잡고 있나 | 힙 덤프 + MAT (Dominator, OQL) | 덤프 중 멈춤, 덤프 파일에 개인정보 |
| 누수 후보를 가볍게 | JFR `memory-leaks-by-class` | profile 설정 비용 (따로 재지 않음) |

상용 APM이 한 화면에서 보여 주는 걸 오픈소스로는 서너 개 도구로 나눠 봐야 했다. Datadog·WhaTap은 써 보지 않아서 직접 비교는 못 했다. 다만 WhaTap 문서도 힙 히스토그램은 GC 전까지 남은 객체를 센다며 시스템 GC 뒤에 보라고 권한다. 어느 도구든 살아 있는 객체만 세려면 GC가 필요하다.

## 정리

관측 기반은 `spring-boot-starter-opentelemetry` + `grafana/otel-lgtm`이다. 앱은 OTLP 하나로 지표·트레이스·로그를 내보내고, 받는 쪽은 나중에 바꿀 수 있다. Spring Boot가 기본으로 계측하지 않는 곳은 직접 채워야 한다. PG 호출은 `feign-micrometer`, SQL은 `datasource-micrometer`, 로그는 OTel 어펜더로 따로 붙였다.

가장 쓸모 있었던 건 `connection` 스팬이다. PG 호출이 커넥션을 쥔 채 실행되는지, 요청이 쿼리가 아니라 커넥션을 기다렸는지가 트레이스 하나에 보인다.

도구마다 기본 설정이 무엇을 기록하는지는 직접 열어 봐야 한다. SQL 스팬과 Feign 스팬은 기본으로 바인드 값과 빌링키를 남기지 않았고, Glowroot는 남겼다.

객체 관측은 질문을 둘로 나눠야 한다. 할당은 Pyroscope(클래스는 JFR)로, 보유는 히스토그램과 힙 덤프로 본다. 어느 쪽이든 비교 대상 없이 한 장만 보면 잘못 읽는다. 힙 덤프 1위였던 k6 연결이 그랬다.

아직 못 본 것도 있다. Tomcat 작업 큐 길이는 이번에 힙에서만 봤고 지표로는 내보내지 못했다. 스레드 스택은 NMT를 켜야 볼 수 있다. 장애 중에도 actuator를 쓰려면 관리 포트를 서비스 포트와 분리해야 한다.

## 한계

- `grafana/otel-lgtm`은 개발·데모용 단일 컨테이너다. 보존 기간, 고가용성, 접근 제어는 다루지 않았다.
- 앱과 관측 백엔드가 모두 한 호스트(Windows + Docker Desktop WSL2)에서 돈다. 관측 백엔드도 앱과 같은 머신의 자원을 쓴다.
- OTel 자바 에이전트, OTel JDBC 계측, SigNoz, Scouter, Elastic APM, SkyWalking과는 비교하지 않았다.
- Datadog·WhaTap·VisualVM은 써 보지 않았다. Datadog Live Heap과의 원리 비교는 소스와 문서 기준이다.
- 메모리 관측 실행과 도구 영향 비교는 각 1회다.
- Pyroscope live 표본 수가 구간마다 크게 다른 이유, JFR GC 루트가 `N/A`로 나온 이유는 확인하지 못했다.

## 참고 자료

- OpenTelemetry: [Documentation](https://opentelemetry.io/docs/) (API·SDK·OTLP·Collector 개념)
- Grafana: [docker-otel-lgtm README](https://github.com/grafana/docker-otel-lgtm) (구성 요소, 개발·데모용이라는 안내)
- Spring: [OpenTelemetry with Spring Boot](https://spring.io/blog/2025/11/18/opentelemetry-with-spring-boot/) (Boot 4의 `spring-boot-starter-opentelemetry`), [Spring Boot Reference — Metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html)
- [datasource-micrometer](https://github.com/jdbc-observations/datasource-micrometer) (`connection`·`query`·`result-set` 스팬, `include-parameter-values`)
- Pyroscope: [Java client](https://grafana.com/docs/pyroscope/latest/configure-client/language-sdks/java/), [Profile types](https://grafana.com/docs/pyroscope/latest/configure-client/profile-types/), [pyroscope-java v2.9.2](https://github.com/grafana/pyroscope-java/tree/v2.9.2), [jfr-parser](https://github.com/grafana/jfr-parser)
- async-profiler: [ProfilerOptions](https://github.com/async-profiler/async-profiler/blob/master/docs/ProfilerOptions.md) (`alloc`, `live`)
- Eclipse MAT: [Download (1.17.0, Java 21 이상)](https://eclipse.dev/mat/download/)
- Glowroot: [Releases](https://github.com/glowroot/glowroot/releases) (0.14.8 릴리스 노트)
- JDK 25: [jcmd](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jcmd.html) (`GC.class_histogram`, `GC.heap_dump`, `JFR.start`)
- HikariCP: [GitHub](https://github.com/brettwooldridge/HikariCP) (지표 이름, `ConcurrentBag`)
- Datadog: [Profile types](https://docs.datadoghq.com/profiler/profile_types/) (Live Heap), [DataDog/java-profiler](https://github.com/DataDog/java-profiler). WhaTap: [인스턴스 성능 분석](https://docs.whatap.io/java/instance-performance-analysis) (힙 히스토그램)
- 측정·진단 기록: [DIAG-02 힙 분석](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md), [DIAG-01 풀 고갈 진단](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md), [EXP-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/experiments/EXP-02-pg-call-in-transaction.md), [모니터링·진단 가이드](https://github.com/YoHanKi/Recommendation/blob/main/docs/04-observability-guide.md), [메모리 분석 가이드](https://github.com/YoHanKi/Recommendation/blob/main/docs/05-memory-analysis-guide.md), [메모리 관측 텍스트 근거](https://github.com/YoHanKi/Recommendation/tree/main/experiments/exp02-pg-in-tx/results/memory)

다음 글: [PG가 25초 늦었을 뿐인데 주변 킥보드 조회가 44초 걸렸다 (feat. 커넥션 풀)](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)
