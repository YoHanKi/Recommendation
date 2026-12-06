# otel과 lgtm (feat. OpenTelemetry, grafana/otel-lgtm)

## TL;DR

| 질문 | 답 |
|---|---|
| 무엇을 붙였나 | 앱: `spring-boot-starter-opentelemetry` + Logback OTel 어펜더 + `feign-micrometer` + `datasource-micrometer`. 로컬: `grafana/otel-lgtm:0.42.0` 컨테이너 하나 + postgres-exporter + Pyroscope 자바 에이전트 |
| 무엇이 보이나 | Hikari 대기 요청 0 → 199, 커넥션 획득부터 반납까지를 담은 `connection` 스팬, 바인드 값 없는 SQL, 로그에서 트레이스로 바로 이동, 대기 시간까지 잡히는 wall 프로파일 |
| 어떤 객체가 쌓이나 | Pyroscope 할당 프로파일로는 '할당한 메서드'까지만 보인다. 클래스별 개수는 `jcmd` 히스토그램·Glowroot로, 누가 참조하고 있는지는 힙 덤프 + MAT로 본다. 풀 고갈 중 늘어난 힙은 부하가 끝나자 반납 전 크기로 돌아왔다(113.8 → 149.8 → 114.2MB). 누수가 아니라 적체였다 |
| 조심할 것 | 관측 도구가 결과를 바꾼다(히스토그램을 켠 정상 코드의 주변 조회 p99 8.3ms → 102.7ms). Glowroot는 기본 설정으로 JDBC 바인드 값을 기록하고, 꺼도 빌링키가 든 PG URL이 남는다 |

이 글은 관측 도구를 골라 붙이고 써 본 기록이다. 이 도구로 실제 장애(PG 지연 → 커넥션 풀 고갈)를 재현한 과정은 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에 따로 정리했다.

## 발단 — 커넥션 풀은 어떻게 확인할까?

가장 단순한 서버에서 볼 수 있는 건 콘솔 로그뿐이다. 로그로 무슨 일이 있었는지는 알 수 있다. 하지만 커넥션이 몇 개 쓰이고 요청이 몇 개 기다리는지, 요청 하나가 25초 중 어디서 시간을 썼는지는 알 수 없다. 결국 개발자가 궁금한 건 아래와 같다.

| 보고 싶은 것 | 필요한 것 |
|---|---|
| 커넥션 풀·요청 스레드·JVM·PostgreSQL 상태 | 지표 (Hikari 대기, Tomcat 스레드, GC, `pg_stat_activity`) |
| 요청 하나가 어디서 시간을 썼나 | 분산 트레이스 (HTTP → 커넥션 → SQL → PG 호출) |
| 오류 로그에서 그 요청으로 | trace_id가 붙은 로그 |
| 스레드가 어디서 기다리나 | 프로파일 (CPU 사용 시간뿐 아니라 대기 시간까지) |

## OpenTelemetry와 LGTM, 무엇일까?

### OpenTelemetry — 텔레메트리를 만들고 내보내는 표준

OpenTelemetry(OTel)는 도구라기보다 표준이다. 앱이 텔레메트리(지표, 트레이스, 로그)를 어떤 형식으로 만들고 어떤 프로토콜로 내보낼지 벤더 중립적으로 정한 CNCF 프로젝트다. 몇 개 레이어로 나뉜다.

| 레이어 | 하는 일 |
|---|---|
| API | 코드에서 스팬·지표·로그를 만드는 인터페이스 |
| SDK | API의 구현. 샘플링, 배치 처리, 내보내기 |
| OTLP | 내보낼 때 쓰는 프로토콜. 포트는 관례상 gRPC 4317, HTTP 4318 |
| Collector | 텔레메트리를 받아(receivers) 가공한 뒤(processors) 백엔드로 보내는(exporters) 중계 서버 |

받은 데이터를 어디에 저장하고 어떻게 보여 줄지는 OTel이 아니라 백엔드가 정한다. 앱은 OTLP로 내보내기만 하면 되고, 백엔드는 Grafana 스택이든 상용 APM이든 바꿀 수 있다. 운영에서 백엔드를 바꿔도 앱 코드는 그대로다. OTel을 쓰는 가장 큰 이유다.

### LGTM — 텔레메트리를 저장하고 조회하는 스택

LGTM은 Grafana Labs 오픈소스 관측 스택의 앞 글자를 딴 이름이다. Loki(로그), Grafana(화면), Tempo(트레이스), Mimir(지표). 코드 리뷰의 그 LGTM과 글자가 같다.

`grafana/otel-lgtm`은 이 스택을 컨테이너 하나에 담은 이미지다. 맨 앞의 OTel Collector가 OTLP를 받아 지표는 Prometheus, 트레이스는 Tempo, 로그는 Loki로 보낸다(이 이미지는 Mimir 대신 Prometheus를 쓴다). 프로파일을 받는 Pyroscope와, 이 넷을 한 화면에서 조회하는 Grafana도 들어 있다.

전체 구성은 이렇다.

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

PostgreSQL 상태(`pg_stat_activity`의 상태별 세션 수, 락, 가장 긴 트랜잭션)는 앱이 아니라 DB에서 가져와야 한다. 그래서 postgres-exporter를 따로 띄우고, lgtm 안의 수집기가 1초마다 스크레이프하게 했다. 이미지 기본 설정에 receiver 하나만 추가하면 된다.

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

Pyroscope 자바 에이전트는 수집기를 거치지 않고 Pyroscope(4040)로 바로 보낸다.

## 어떤 걸 볼 수 있을까? — 같은 요청을 네 개의 화면으로

정상일 때의 화면과, 다음 글에서 재현한 장애(가짜 PG 승인 지연 25초 + 반납 20건 동시 → 커넥션 풀 고갈, 조건 A) 중의 화면을 함께 실었다.

### 지표 — PromQL로 커넥션 풀 확인하기

![Explore에서 Hikari 대기 요청 조회](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-prometheus-explore-hikari.png)

위쪽 빨간 상자가 PromQL `hikaricp_connections_pending`, 아래 상자가 1초 간격 결과다. 0이던 값이 반납 20건이 들어오자마자 200 근처로 올라가 50초 가까이 유지되다가 0으로 떨어진다.

커넥션을 기다린 요청은 최대 199개였다([EXP-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/experiments/EXP-02-pg-call-in-transaction.md)). 로그로는 '느리다'까지만 알 수 있던 상황이 숫자로 나온다. 자주 쓴 지표 이름은 아래와 같다(Prometheus에 저장된 이름 기준).

| 보려는 것 | Prometheus 이름 |
|---|---|
| 커넥션 사용·대기·시간 초과 | `hikaricp_connections_active`, `hikaricp_connections_pending`, `hikaricp_connections_timeout_total` |
| 요청 스레드 | `tomcat_threads_busy`, `tomcat_threads_config_max` |
| PG 호출 | `http_client_requests_milliseconds_bucket` (`clientName`) |
| JVM | `jvm_threads_states`, `jvm_memory_used_bytes`, `jvm_gc_pause_milliseconds_bucket` |
| PostgreSQL | `pg_stat_activity_count` (`state`), `pg_stat_activity_max_tx_duration`, `pg_locks_count` |

### 트레이스 — connection 스팬으로 커넥션 점유 시간 확인하기

정상 상태의 주변 조회 요청이다.

![정상 주변 조회 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-tempo-trace-nearby.png)

맨 위 상자가 HTTP 서버 스팬(2.55ms), 그 아래 상자가 `connection` 스팬(1.66ms, 커넥션 획득부터 반납까지), 그 안이 SQL `query` 스팬이다.

요청 2.55ms 중 커넥션을 점유한 시간이 1.66ms, 쿼리는 그중 350µs다. 장애 때는 둘이 크게 벌어진다. 다음 글의 26.3초짜리 주변 조회는 `connection` 스팬이 26.3초였고 쿼리는 1ms도 안 됐다. 쿼리가 느렸는지, 커넥션을 기다렸는지를 스팬 길이만 보고 구분할 수 있다.

트랜잭션과 외부 호출의 경계도 확인할 수 있다. 카드 등록은 PG에서 빌링키를 발급받아 저장하는 요청이다.

![카드 등록 트레이스](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-tempo-trace-card-registration.png)

위에서부터 첫 트랜잭션의 `connection`(1.91ms), PG 빌링키 발급 Feign 스팬 `HTTP POST`(3.65ms), 두 번째 트랜잭션의 `connection`(8.22ms)이다. 아래 상자는 SQL 스팬 속성이다. `insert into payment_methods (...) values (?,?,...)`처럼 바인드 값 없이 자리표시자만 남는다.

Feign 스팬은 두 `connection` 스팬 사이에 있다. PG를 호출하는 동안 커넥션을 잡고 있지 않다는 걸 코드를 읽지 않아도 트레이스에서 바로 확인할 수 있다. `HTTP POST`가 `connection` 안으로 들어가면 다음 글에서 다룬 장애가 된다. SQL 스팬을 붙인 가장 큰 이유가 이 확인이다.

### 로그 — trace_id로 해당 요청의 트레이스 찾기

![로그에서 트레이스로](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-loki-log-trace-link.png)

맨 위 상자가 LogQL(서비스 라벨 + 문자열 필터), 가운데 상자가 Hikari 획득 시간 초과 로그, 아래 상자가 그 로그의 trace_id 링크다.

로그 한 줄에 풀 이름, 대기 시간, 그 시점의 풀 상태가 다 있다. `whik-main - Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=198)`. trace_id를 누르면 Tempo에서 이 요청의 트레이스가 바로 열린다. 시각을 맞춰 가며 로그와 트레이스를 대조하지 않아도 된다.

### 프로파일 — wall 프로파일로 대기 시간 확인하기

Pyroscope는 자바 에이전트(2.9.2, async-profiler 4.5 내장)로 붙였다. `-javaagent`로 붙지만 바이트코드를 수정하지 않고 샘플링한다. 이벤트는 `wall`로 둬서 CPU를 쓰든 기다리든 시간을 세게 했다. 이번 장애에는 wall이 꼭 필요했다.

![CPU 플레임 그래프](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-otel-pyroscope-flame-cpu.png)

CPU 프로파일이다. 왼쪽 상자는 함수별 CPU 시간 표, 오른쪽 위 상자는 플레임 그래프(막대 폭이 CPU 시간)다. 그래프 안 왼쪽 상자가 JIT 컴파일(C2), 오른쪽 큰 상자가 요청 처리(Tomcat → Spring → Hibernate)다.

CPU 프로파일로는 CPU를 많이 쓰는 코드를 찾는다. 그런데 커넥션 풀이 고갈되면 요청 스레드 대부분이 `ConcurrentBag.borrow`에서 파킹돼 CPU를 거의 쓰지 않는다. 장애 동안 앱 CPU는 2코어 기준 200% 중 5~35%였다([DIAG-01](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)). CPU 플레임 그래프만 보면 한가한 서버처럼 보인다. wall 프로파일은 대기 시간도 센다. 같은 장애를 wall로 보면 반납 후 60초 동안 커넥션 대기가 2.63시간, PG 호출이 7.70분으로 대부분을 차지한다(모든 스레드 합계). 이 캡처는 다음 글에 있다.

### 대시보드 — 장애 중 JVM 스레드 상태 확인하기

![장애 중 JVM 스레드 상태](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-grafana-exp02-jvm-threads-A.png)

JVM 스레드 상태 패널이다. 빨간 상자(반납 20건부터 약 55초) 구간에서 빨간 선 timed-waiting은 200 위로 올라가고, 파란 선 runnable은 바닥에 머문다.

스레드는 200개 넘게 살아 있지만 실제로 실행 중인 스레드는 거의 없다. 도구마다 확인할 수 있는 범위가 다르다. 지표는 '무언가를 기다린다'까지, 트레이스는 '무엇을 기다리나'(커넥션)까지, 스레드 덤프와 wall 프로파일은 '코드 어디서'(`ConcurrentBag.borrow`)까지 알려 준다. 원인은 화면 하나로는 안 나오고 넷을 함께 봐야 나온다. 이 순서로 장애를 추적한 과정은 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에 정리했다.

## 어떤 객체가 쌓이는지도 볼 수 있을까?

Datadog이나 WhaTap 같은 상용 APM에서는 어떤 객체가 쌓이는지 실시간으로 볼 수 있다. 오픈소스 도구로도 가능한지 확인해 봤다.

먼저 질문을 둘로 나눠야 한다.

| 질문 | 도구가 답하는 방식 |
|---|---|
| 무엇을 많이 할당하나 (할당 속도) | 할당을 샘플링해서 어느 코드가 할당했는지 알려 준다 |
| 무엇이 살아남아 쌓이나 (보유) | 살아 있는 객체를 클래스별로 세고, 누가 참조하는지 알려 준다 |

요청마다 큰 배열을 만들고 바로 버리는 코드는 할당 순위 1위지만 보유 쪽에서는 보이지 않는다. 누수는 보유 쪽 질문이다.

메모리 관측 도구는 측정 결과를 바꾼다. 그래서 아래 실행은 모두 공식 측정과 따로 돌렸다([DIAG-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)).

### JVM 지표 — Old Gen 사용량 확인하기

A의 공식 측정 3회에서 고갈 56초 동안 Old로 42.5~51MB가 승격됐다. 회복 뒤 60초 동안 승격은 0~0.4MB로 거의 없었는데도, G1 Old Gen 사용량 최대값은 161.7~169MB로 반납 전(121.5~123MB)까지 내려오지 않았다. 그래프만 보면 누수 같다.

G1은 Old 점유율이 기준(IHOP)을 넘어야 혼합 GC를 시작한다. 그래서 Old가 줄지 않는 건 객체가 아직 살아 있거나, 죽었지만 아직 수거되지 않았거나 둘 중 하나다. 지표로는 둘을 구분할 수 없어 살아 있는 객체를 직접 세야 한다.

### Pyroscope — 할당 프로파일로 할당 위치 찾기

Pyroscope 에이전트에 설정 두 줄을 더해 할당 프로파일을 켰다.

```yaml
PYROSCOPE_PROFILER_ALLOC: 512k   # 약 512KB 할당마다 샘플 하나
PYROSCOPE_ALLOC_LIVE: "true"     # 내보낼 때 아직 수거되지 않은 샘플만 따로 남긴다
```

![조건 A의 할당 프로파일](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-A.png)

A에서 반납 후 60초 동안의 할당 프로파일이다. 1위(빨간 상자) `java/lang/reflect/Method.copy`는 할당된 클래스가 아니라 할당한 메서드다. 2위는 SQL 스팬 계측(datasource-micrometer 안의 datasource-proxy)이 컨텍스트 객체를 만드는 곳이다.

기대한 건 `byte[]` 몇 MB, `Request` 몇 개 같은 클래스 목록이었다. async-profiler는 할당 이벤트에 클래스를 기록한다. 그런데 Pyroscope가 변환에 쓰는 Grafana `jfr-parser`는 스택만 쓰고 클래스 필드는 쓰지 않는다. 같은 구간을 JFR `allocation-by-class`로 보면 클래스(`java.lang.reflect.Method`)가 나온다.

같은 부하를 건 D(정상 코드)도 플레임 그래프 모양은 거의 같았고, 차이는 양에서 났다. D는 823~927MB로 일정했고, A는 반납 전 30초 512MB → 고갈 앞 30초 156.5MB → 뒤 30초 1,318.5MB였다. 막혀 있는 동안에는 할당이 거의 없다가, 풀린 뒤 밀린 요청을 한꺼번에 처리했다.

live 프로파일에서는 고갈 중 1위가 `io/pyroscope/vendor/okio/Segment.<init>`, Pyroscope 에이전트의 업로드 버퍼였다. 에이전트가 10초마다 프로파일러를 멈추고 내보낸 뒤 다시 시작해서(v2.9.2 소스), live에는 최근 10초 안의 할당만 남고 고갈 내내 살아 있던 객체는 빠진다. Datadog Live Heap도 JVMTI `SampledObjectAlloc`과 약한 참조를 쓰는 같은 원리지만, 세션을 넘겨 추적하는지는 확인하지 못했다.

Pyroscope 할당 프로파일로는 '어느 코드가 할당을 많이 하나'까지 볼 수 있다. '무엇이 쌓이나'는 다른 도구가 필요하다.

### jcmd — 클래스 히스토그램으로 살아 있는 객체 세기

`jcmd <pid> GC.class_histogram`은 Full GC를 요청한 뒤 살아 있는 객체를 클래스별로 센다. 반납 시각 기준으로 정해진 초마다 찍어 비교했다. 힙 합계의 A 값은 힙 덤프를 뜬 실행 기준이다.

| 클래스 | 무엇인가 | A (풀 고갈) | D (정상 코드) |
|---|---|---|---|
| (힙 합계) | 살아 있는 객체 전체 | 113.8MB → 149.8MB(+90초, 부하 중) → 114.2MB(+140초, 부하 끝) | 114.4 → 133.9 → 98.9MB |
| `NioEndpoint$NioSocketWrapper` | 열린 연결 | 935 → 1,969(+20초) → 2,020(+40초) | 960 → 1,980(+20초) → 0(+140초) |
| `Http11Processor`, `Request` | 처리 중 요청 | 3 → 200 | 22·24에서 멈춤 |
| `TaskThread` | 요청 스레드 | 12 → 202 | - |
| `LinkedBlockingQueue$Node` | Tomcat 작업 큐의 칸 | 5 → 573(+20초) → 984(+40초) → 5 | - |
| `LinkedTransferQueue$DualNode` | Hikari에서 커넥션을 기다리는 칸 | 7 → 197 → 6 | - |

부하가 끝나자 A의 살아 있는 힙은 반납 전 크기로 돌아왔다. 열린 연결은 D에서도 똑같이 2,000개 가까이 늘었다. 이 숫자는 뒤의 MAT에서 다시 나온다.

### Glowroot — 장애 중 힙 히스토그램 확인하기

jcmd는 찍어 두고 나중에 봐야 한다. 장애 중에 화면으로 바로 보려고 오픈소스 APM인 Glowroot(0.14.8)를 `-javaagent`로 붙였다. Glowroot UI는 서비스의 Tomcat이 아닌 자체 Netty 서버에서 돈다. 그래서 요청 스레드 200개가 모두 막힌 반납 +15초에도 힙 히스토그램을 열 수 있었다.

![Queue로 걸러 본 힙 히스토그램](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-queue-peak-A.png)

Heap histogram을 `Queue`로 거른 화면이다. 위 상자가 Tomcat 작업 큐의 칸(`LinkedBlockingQueue$Node` 794개), 아래 상자가 Hikari에서 커넥션을 기다리는 칸(`LinkedTransferQueue$DualNode` 197개)이다.

Hikari 대기 칸 197개는 Prometheus에서 본 대기 요청 최대 199와 거의 같다(실행은 다르다). Tomcat 작업 큐 794칸은 지표에 없는 숫자다. 다음 글에서 k6 최악 지연(45.5초)이 서버 지표(30초)보다 긴 이유를 이 큐 대기로 추정했는데, 지표로는 못 잰 그 큐가 힙에서는 보였다.

![반납 트랜잭션의 시간 분해](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-glowroot-exp02-transaction-return-A.png)

반납 트랜잭션의 1분 집계다. 평균 37.6초가 PG 호출(위 상자, `http client` 25,006ms)과 커넥션 획득 대기(아래 상자, `jdbc get connection` 12,572ms)로 나뉜다. SQL 실행은 수십 ms뿐이다. 주변 조회는 평균 2.09초 중 2.08초가 `jdbc get connection`이었다. 트레이스로는 요청 하나씩, Glowroot로는 엔드포인트별 평균으로 본다.

### Glowroot 주의 — 기본 설정이 기록하는 값 확인하기

Glowroot는 기본 설정으로 JDBC 바인드 값을 모두 기록한다(`captureBindParametersIncludes: [".*"]`). 요청 파라미터도 비밀번호·토큰 등 몇 가지만 가리고 모두 기록한다(`captureRequestParameters: ["*"]`). 이 서버는 바인드 값에 개인정보 암호문과 빌링키가 들어가서 둘 다 껐다.

그래도 남는 게 있었다.

- 느린 트레이스 상세의 `Request query string`: 주변 조회의 `lat=…&lng=…`(이용자 위치)
- HTTP 클라이언트 항목: PG 호출 전체 URL `POST http://wiremock-pg:8080/v1/billing/<빌링키>`

빌링키가 URL에 그대로 찍힌 걸 봤을 때의 반응이다.

![입틀막](https://velog.velcdn.com/images/dygks684/post/324f7bb3-b00c-4742-8437-4008bd623300/image.png)

feign-micrometer는 트레이스에 템플릿 URL(`/v1/billing/{billingKey}`)을 남기지만, Glowroot는 값이 채워진 실제 URL을 기록한다. 플러그인 설정에서 이걸 끄는 속성은 찾지 못했다. 실험 값은 가짜(`bk_exp_…`, 서울시청 좌표)였다. 에이전트 방식 APM을 붙이기 전에는 기본 설정이 무엇을 기록하는지부터 확인해야 한다.

### MAT — 힙 덤프로 객체를 잡고 있는 참조 찾기

히스토그램으로는 개수만 알 수 있다. 누가 참조하는지는 힙 덤프를 떠서 Eclipse MAT로 봐야 한다. 반납 +20초 무렵 `jcmd GC.heap_dump`로 250MB 덤프를 떴고, 그동안 앱이 1.735초 멈췄다.

![MAT Leak Suspects](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-mat-exp02-suspects-A.png)

위 상자는 덤프 시점의 살아 있는 힙 122.9MB다(덤프는 Full GC 뒤에 뜬다). 아래 상자가 Problem Suspect 1이다. `NioEndpoint$NioSocketWrapper` 1,996개가 34.3MB, 살아 있는 힙의 26.6%를 차지한다.

리포트 제목까지 'Leak Suspects'라 Tomcat 소켓 누수처럼 보인다. 그런데 이 숫자는 앞에서 본 적이 있다.

![의심의 눈초리](https://velog.velcdn.com/images/dygks684/post/c9bfc516-f86d-4484-9460-4bc468a9f6fa/image.png)

연결당 `byte[]`가 약 16.5KB(7,190개, 32.9MB)다. k6는 시나리오마다 VU 1,000개를 미리 만들고, VU마다 keep-alive 연결을 하나씩 연다. 시나리오가 둘이면 2,000개 남짓이다. jcmd 히스토그램에서 D의 연결이 똑같이 늘었다가 0이 된 이유다.

누수가 아니라 부하 도구가 열어 둔 연결이었다. Leak Suspects는 가장 큰 메모리를 차지한 객체를 알려 줄 뿐이다. 그게 누수인지는 D 같은 비교 대상이 있어야 판단할 수 있다.

![MAT Top-Level Dominator Classes](https://raw.githubusercontent.com/YoHanKi/Recommendation/main/docs/assets/captures/phase03/20261206-P13-mat-exp02-dominator-A.png)

Top-Level Dominator Classes 화면이다. 맨 위가 연결 1,996개, 가운데 두 상자가 처리 중 요청 200개(`Response`, `Request`), 맨 아래가 요청 스레드 202개(`TaskThread`)다. A에서만 늘어난 건 처리 중 요청과 요청 스레드다. 처리 중 요청 200개의 `Request`·`Response`·입출력 버퍼를 합치면 약 12.5MB(요청당 약 62KB)다.

OQL로 대기 칸도 셌다. Tomcat 작업 큐(`TaskQueue`)의 `count`는 594였고, 이 큐가 차지한 메모리는 28,776바이트였다. Hikari `ConcurrentBag`의 `waiters`는 191이었다. 기다리는 요청은 많았지만 대기 칸 하나하나는 가벼웠다.

### JFR — 클래스별 할당과 누수 후보 확인하기

JDK 기본 JFR(`settings=profile`)을 켜고 `jfr view`로 표를 뽑았다.

- `allocation-by-class` 1위는 `java.lang.reflect.Method`(12.37%)다. Pyroscope에서 `Method.copy`로만 나오던 할당의 클래스다.
- `memory-leaks-by-class`의 누수 후보는 `Http11Processor`, `MessageBytes`, `char[]`, `SocketBufferHandler`다. 고갈 중에 만든 Tomcat 처리기와 버퍼로, MAT와 결론이 같다.

GC 루트 경로는 `path-to-gc-roots=true`를 줬는데도 `N/A`로 나왔다(원인 미확인).

### 판단 — 누수와 적체 구분하기

풀 고갈 동안 힙에서 늘어난 건 세 가지였고, 모두 상한이 있는 값에 묶여 있었다([DIAG-02](https://github.com/YoHanKi/Recommendation/blob/main/docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)).

| 무엇 | 개수를 정하는 것 |
|---|---|
| 열린 연결마다의 소켓 버퍼 | 연결 수. 이번에는 k6 VU 수가 정했다. 상한은 `server.tomcat.max-connections`(Boot 4.2 기본 8,192) |
| 처리 중 요청의 처리기·버퍼 + 요청 스레드 | `server.tomcat.threads.max`(200). 처리기는 요청이 끝나도 Tomcat 처리기 캐시(기본 200)에 남지만 더 늘지 않는다 |
| 기다리는 요청의 칸 (Tomcat 작업 큐, Hikari 대기) | 합쳐서 수십 KB. Tomcat 큐는 기본 상한이 `Integer.MAX_VALUE`라 사실상 연결 수가 정한다 |

메모리는 응답 시간이 길어진 만큼 늘었다. 도착률이 같을 때 응답이 길어지면 동시에 처리 중인 요청이 늘어난다(리틀의 법칙). 누수는 원인이 사라져도 계속 늘고, 적체는 원인이 사라지면 줄어든다. 이번에는 줄었다.

Old Gen이 내려오지 않은 건 고갈 중 Old로 승격된 요청 객체를 G1이 아직 수거하지 않았기 때문으로 본다. Full GC를 강제하는 히스토그램에서는 이 객체들이 빠진다. G1 로그로 확인하지는 않았다(추정). 늘어난 요청 스레드의 스택은 힙 밖이라 어느 도구에도 나오지 않았다(NMT를 켜지 않아 미확인).

### 관측 비용 — 도구가 측정 결과를 바꾸는 정도 확인하기

도구를 하나씩 켠 실행(각 1회)을 공식 측정과 비교했다.

| 켠 것 | 조건 | 반납 p50 | 주변 조회 p99 | 획득 시간 초과 | 판단 |
|---|---|---|---|---|---|
| 없음 (공식 3회) | A | 25.0s | 43.8s | 8 (7~9) | 기준 |
| 히스토그램 5번 + JFR | A | 25.0s | 39.4s | 0 | 달라짐. Full GC가 대기 순서를 바꾼 것으로 추정 |
| Glowroot | A | 25.0s | 44.3s | 8 | 장애 양상은 같음 |
| 없음 (공식 3회) | D | 23ms | 8.3ms | 0 | 기준 |
| Pyroscope alloc 512k + live | D | 57ms | 13.0ms | 0 | 달라짐. 짧은 요청 지연이 1.5~2.5배 |
| 히스토그램 6번 | D | 20ms | 102.7ms | 0 | 달라짐. Full GC(139~164ms)가 p99에 그대로 나온다 |
| Glowroot | D | 39ms | 9.0ms | 0 | 쓰기 요청이 1.6배 안팎 느려짐 |

수십 초짜리 장애는 도구를 켜도 그대로 보인다. A는 무엇을 켜도 주변 조회 p99가 40초 안팎이었다. 하지만 정상 경로의 ms 단위 지연은 달라진다. 그래서 메모리 관측을 켠 실행은 관찰용으로만 쓰고, 어느 도구가 결과를 바꿨는지 알 수 있게 도구별로 따로 돌렸다.

### 도구 선택 — 질문별로 도구 고르기

| 알고 싶은 것 | 도구 | 비용 |
|---|---|---|
| 힙이 늘고 있나, GC가 힘든가 | Prometheus JVM 지표 | 거의 없음 |
| 어느 코드가 할당을 많이 하나 | Pyroscope alloc (클래스는 JFR `allocation-by-class`) | 짧은 요청 지연이 늘 수 있다 |
| 지금 어떤 클래스가 몇 개 살아 있나 | `jcmd GC.class_histogram` 시계열, Glowroot 힙 히스토그램 | 볼 때마다 Full GC |
| 누가 참조하고 있나 | 힙 덤프 + MAT (Dominator, OQL) | 덤프 중 멈춤, 덤프 파일에 개인정보 |
| 누수 후보를 가볍게 | JFR `memory-leaks-by-class` | profile 설정 비용 (따로 재지 않음) |

상용 APM에서 한 화면에 나오는 정보를 오픈소스로는 서너 개 도구에 나눠 봐야 했다. 어느 도구든 살아 있는 객체만 세려면 GC가 필요하다(WhaTap 문서도 힙 히스토그램은 GC 뒤에 보라고 권한다).

## 정리

앱은 OTLP 하나로 지표·트레이스·로그를 내보내고, 받는 쪽(`grafana/otel-lgtm`)은 나중에 바꿀 수 있다.

가장 쓸모 있었던 건 `connection` 스팬이다. PG를 호출하는 동안 커넥션을 잡고 있는지, 요청이 쿼리가 아니라 커넥션을 기다렸는지 트레이스 하나로 알 수 있다.

객체 관측은 할당(Pyroscope, 클래스는 JFR)과 보유(히스토그램, 힙 덤프)로 나눠서 본다. 어느 쪽이든 비교 대상 없이 한 장만 보면 잘못 읽는다. 힙 덤프 1위였던 k6 연결이 그랬다.

## 한계

- `grafana/otel-lgtm`은 개발·데모용 단일 컨테이너다. 보존 기간, 고가용성, 접근 제어는 다루지 않았다.
- OTel 자바 에이전트, SigNoz, Scouter, Elastic APM, SkyWalking과는 비교하지 않았다. Datadog·WhaTap은 소스와 문서로만 봤다.
- 메모리 관측 실행과 도구 영향 비교는 각 1회다.

## 참고 자료

- [OpenTelemetry Documentation](https://opentelemetry.io/docs/), [docker-otel-lgtm](https://github.com/grafana/docker-otel-lgtm), [OpenTelemetry with Spring Boot](https://spring.io/blog/2025/11/18/opentelemetry-with-spring-boot/)
- [pyroscope-java v2.9.2](https://github.com/grafana/pyroscope-java/tree/v2.9.2), [jfr-parser](https://github.com/grafana/jfr-parser), [DataDog/java-profiler](https://github.com/DataDog/java-profiler)

다음 글: [PG가 25초 늦었을 뿐인데 주변 킥보드 조회가 44초 걸렸다 (feat. 커넥션 풀)](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)
