# 핀포인트 대신 컨테이너 하나로 JVM 속을 들여다봤다 (feat. OpenTelemetry, grafana/otel-lgtm)

> 한 줄 요약: 로그만으로는 커넥션 풀 안이 보이지 않아서 관측 도구를 붙였다. 처음 떠올린 건 Pinpoint였지만 로컬용 Docker 저장소는 archived였고 지원 범위에 Spring Boot 4.2가 없었다. 대신 Spring Boot 4의 OpenTelemetry 스타터로 지표·트레이스·로그를 OTLP 하나로 내보내고 `grafana/otel-lgtm` 컨테이너 하나로 받았다. 의존성 두 줄이면 될 줄 알았는데 PG 호출 지표, SQL 스팬, 기본 JVM 대시보드가 저마다 다른 이유로 비어 있었다. 마지막에는 '어떤 객체가 쌓이는지'까지 오픈소스로 쫓아 봤다. 힙 덤프 1위는 하마터면 누수로 읽을 뻔한, 부하 도구의 소켓이었다.

## TL;DR

| 질문 | 답 |
|---|---|
| 무엇을 붙였나 | 앱: `spring-boot-starter-opentelemetry` + Logback OTel 어펜더 + `feign-micrometer` + `datasource-micrometer`. 로컬: `grafana/otel-lgtm:0.42.0` 컨테이너 하나 + postgres-exporter + Pyroscope 자바 에이전트 |
| 왜 Pinpoint가 아닌가 | `pinpoint-docker` 저장소가 2026-10-30 기준 archived, HBase·Pinot·Kafka·ZooKeeper까지 띄워야 하고, 에이전트 지원 범위에 Boot 4.2가 없다 |
| 무엇이 보이나 | Hikari 대기 요청 0 → 199, 커넥션을 요청해서 돌려줄 때까지를 그린 `connection` 스팬, 바인드 값 없는 SQL, 로그에서 트레이스로 한 번에 이동, 스레드가 기다린 시간까지 세는 wall 프로파일 |
| 그냥은 안 됐던 것 | Feign 지표는 `feign-micrometer`가 있어야 켜지고, SQL 스팬은 기본 계측에 없고, lgtm 기본 JVM 대시보드는 지표 이름이 안 맞아 비어 있고, Git Bash는 암호화 키를 경로로 바꿨다 |
| 어떤 객체가 쌓이나 | Pyroscope 할당 프로파일은 '할당한 메서드'만 보여 준다. 클래스별 개수는 `jcmd` 히스토그램·Glowroot, 누가 붙잡고 있나는 힙 덤프 + MAT. 풀 고갈 중 늘어난 힙은 부하가 끝나자 반납 전 크기로 돌아왔다 (113.8 → 149.8 → 114.2MB). 누수가 아니라 적체였다 |
| 조심할 것 | 관측 도구가 결과를 흔든다 (히스토그램을 켠 정상 코드의 주변 조회 p99 8.3ms → 102.7ms). Glowroot는 기본 설정으로 JDBC 바인드 값을 기록하고, 꺼도 빌링키가 든 PG URL이 남는다 |

이 글은 관측 도구를 고르고, 붙이고, 써 본 기록이다. 이 도구로 실제 장애(PG 지연 → 커넥션 풀 고갈)를 재현한 이야기는 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)에 따로 적었다.

## 발단 — 로그만으로는 커넥션 풀 안이 안 보였다

휙(가칭)은 공유 킥보드 서비스다. Phase 2에서 반납 → 결제 흐름을 만든 뒤 설계 리뷰 질문 하나에 답을 적었는데 반만 맞았다. 고쳐 적은 답은 'PG 응답을 기다리는 동안 커넥션 10개가 묶이고, 커넥션이 필요한 모든 API가 그 뒤에 줄을 선다'였다. 그럴듯했지만 여전히 머릿속 그림이었다. 직접 터뜨려 보기로 했는데, 터뜨리기 전에 문제가 하나 있었다. 터졌을 때 볼 게 없었다.

그때까지 이 서버에서 볼 수 있는 건 콘솔 로그뿐이었다. 로그는 무슨 일이 있었는지는 알려 주지만, 커넥션 몇 개가 쓰이고 몇 개의 요청이 기다리는지, 요청 하나가 25초 중 어디서 시간을 썼는지는 알려 주지 않는다. 필요한 걸 적어 보니 이랬다.

| 보고 싶은 것 | 무엇으로 |
|---|---|
| 커넥션 풀·요청 스레드·JVM·PostgreSQL 상태 | 지표 (Hikari 대기, Tomcat 스레드, GC, `pg_stat_activity`) |
| 요청 하나가 어디서 시간을 썼나 | 분산 트레이스 (HTTP → 커넥션 → SQL → PG 호출) |
| 오류 로그에서 그 요청으로 | trace_id가 붙은 로그 |
| 스레드가 어디서 기다리나 | 프로파일 (CPU를 쓴 시간만이 아니라 기다린 시간까지) |

조건도 붙였다. 돈이 들지 않는 오픈소스일 것, 노트북 한 대(Windows + Docker Desktop)에서 돌 것, Spring Boot 4.2와 JDK 25에서 동작할 것. 마지막 조건이 생각보다 많은 걸 걸러 냈다.

이 글은 그 조건으로 도구를 고르고, 붙이면서 막힌 곳을 뚫고, 그걸로 JVM 안을 어디까지 볼 수 있었는지 정리한 기록이다.

## 핀포인트 쓰려다가 접은 이유

국내에서 자바 APM이라고 하면 Pinpoint가 먼저 떠오른다. 네이버가 만든 오픈소스이고, 서비스 간 호출을 그린 서버 맵과 요청별 콜 스택으로 유명하다. 처음엔 별 고민 없이 Pinpoint를 띄울 생각이었다.

확인해 보니 세 가지가 걸렸다 (조사일 2026-12-06, [study-log](../docs/study-log.md) Phase 3). 로컬에서 띄우는 길인 `pinpoint-docker` 저장소가 archived 상태였다(마지막 push 2026-10-30). 구성도 무겁다. 수집기·웹·배치에 더해 HBase, Pinot, Kafka, ZooKeeper 두 대가 같이 떠야 하는데, 노트북 한 대에서 실험 앱·DB·부하 생성기와 함께 돌리기에는 부담이다. 그리고 최신 v4.0.1(2026-11-09)이 명시한 지원 범위는 Spring Boot 4.1·Spring 7까지였다. 이 프로젝트는 Boot 4.2다.

세 번째가 결정적이었다. 에이전트 방식 APM은 클래스 바이트코드를 직접 고쳐 계측을 끼워 넣는다. 에이전트가 프레임워크 버전을 따라와 주지 않으면 계측이 빠지거나 아예 붙지 않는다. APM 하나 때문에 Boot 4.2로 짜 놓은 서버의 버전을 내릴 수는 없었다.

그럼 현업에서는 뭘 쓰나 싶어 채용 공고를 훑었다. 표본이 작다는 건 먼저 밝혀 둔다. 점핏에서 기술 태그로 걸리는 공고 수를 2026-12-06에 조회했고, 공유 모빌리티 회사 공고를 포함해 약 8건을 직접 읽었다.

| 태그 | 점핏 공고 수 |
|---|---|
| Elasticsearch | 12 (검색 엔진 용도 포함) |
| Grafana | 8 |
| Prometheus | 7 |
| Datadog | 4 |
| Pinpoint, Scouter, WhaTap, Jennifer | 0 |

Prometheus·Grafana가 가장 자주 보였고 대부분 DevOps 공고의 우대 사항이었다. 직접 읽은 공고 중에는 쏘카 Platform Engineer가 우대 사항에 Datadog, Prometheus/Grafana, OpenTelemetry를 함께 적었고, 킥보드 회사 두 곳은 관측 도구 이름을 아예 적지 않았다. 국산 APM 넷이 모두 0인 건 의외였는데, 점핏 API는 없는 태그에도 0을 돌려준다. '공고가 없다'와 '그런 태그가 없다'를 가를 수 없으니 이 0에 큰 의미를 두면 안 된다. 통계라기보다 분위기를 본 정도다.

후보를 정리하면 이렇다. 직접 띄워 보지 않은 건 그렇다고 적었다.

| 후보 | 구성 | Boot 4.2 / JDK 25 | 이번 판단 |
|---|---|---|---|
| Prometheus + Grafana 직접 조립 | 지표만. 트레이스·로그·프로파일은 백엔드를 따로 붙여 연결해야 한다 | 지표 노출은 Boot 기본 (Actuator + Micrometer) | 공고에서 가장 많이 보임. 결국 아래 이미지와 같은 부품을 쓴다 |
| `grafana/otel-lgtm` | 수집기 + Prometheus + Tempo + Loki + Pyroscope + Grafana를 이미지 하나에. 개발·데모용 | 앱은 OTLP만 내보내면 된다 | 채택 |
| Pinpoint | 에이전트 + 수집기·웹·배치 + HBase·Pinot·Kafka·ZooKeeper | v4.0.1이 Boot 4.1까지 명시 | 제외 |
| Apache SkyWalking | 자바 에이전트 + 백엔드(OAP) | 릴리스 노트상 9.8.0이 Spring 7·Boot 4, 9.6.0이 JDK 25 지원 | 문서만 봤다. 띄우지 않음 |
| SigNoz | OpenTelemetry 기반 올인원 | 미확인 | 띄우지 않음 |
| Scouter | 에이전트 + 수집 서버 | 미확인 | 조사하지 않음 |
| Glowroot | 에이전트 하나에 웹 UI 내장 | 0.14.8이 동작 (나중에 확인) | 이때는 보지 않았다. 뒤에서 객체 관측용으로 붙인다 |
| Elastic APM | 에이전트 + Elastic 스택 | 문서상 에이전트 1.57.1부터 Boot 4.x | 붙여 보지 않음 |

Prometheus + Grafana를 직접 조립하는 게 공고와 가장 가깝다. 다만 그건 지표까지다. 트레이스는 Tempo, 로그는 Loki, 프로파일은 Pyroscope를 각각 붙이고 서로 이어야 한다. 그 조립을 미리 해 둔 이미지가 `grafana/otel-lgtm`이다. 안에 든 부품이 Prometheus·Grafana 그대로라 공고에서 본 것과도 이어진다. 그래서 이걸 골랐다. 지금은 잠정 선택이고, 정식 비교는 관측 도구 ADR로 따로 남긴다.

## OpenTelemetry와 LGTM — 이름부터 풀고 가자

### OpenTelemetry는 만드는 쪽과 받는 쪽 사이의 약속이다

OpenTelemetry(OTel)는 도구라기보다 표준이다. 앱이 텔레메트리(지표, 트레이스, 로그)를 어떤 모양으로 만들고 어떤 프로토콜로 내보낼지를 벤더와 상관없이 정해 둔 CNCF 프로젝트다. 몇 개 층으로 나뉜다.

| 층 | 하는 일 |
|---|---|
| API | 코드에서 스팬·지표·로그를 만드는 인터페이스 |
| SDK | API의 구현. 샘플링, 묶어 보내기, 내보내기 |
| OTLP | 내보낼 때 쓰는 프로토콜. gRPC는 4317, HTTP는 4318 포트가 관례다 |
| Collector | 텔레메트리를 받아서(receivers) 가공하고(processors) 백엔드로 보내는(exporters) 중계 서버 |

OTel이 정하지 않는 것도 있다. 받은 걸 어디에 저장하고 어떻게 보여 줄지는 백엔드 몫이다. 그래서 앱은 OTLP로만 내보내고, 받는 쪽은 Grafana 스택이든 상용 APM이든 바꿔 끼울 수 있다. 이 '바꿔 끼울 수 있다'가 OTel을 쓰는 이유의 대부분이다. 나중에 운영 환경에서 백엔드를 바꿔도 앱 코드는 그대로 둘 수 있다.

### 라이브러리로 붙이느냐, 에이전트로 붙이느냐

자바 앱에서 텔레메트리를 만드는 방법은 크게 둘이다.

| | 라이브러리 방식 (이번 선택) | 에이전트 방식 |
|---|---|---|
| 붙이는 법 | 의존성과 설정 | `-javaagent`로 JVM이 뜰 때 바이트코드를 고친다 |
| 예 | `spring-boot-starter-opentelemetry` (Micrometer → OTel) | OTel 자바 에이전트, Pinpoint, SkyWalking, Glowroot, Elastic APM |
| 새 프레임워크 버전 | Spring Boot가 직접 맞춘다 | 에이전트가 따라와야 한다 |
| 빈 곳 | Boot가 기본으로 계측하지 않는 곳은 직접 채운다 | 넓게 자동으로 잡는다 |

Spring Boot 4.0에서 `spring-boot-starter-opentelemetry`가 새로 생겼다. Spring은 원래 Micrometer로 계측한다. HTTP 서버 요청이나 `@Scheduled` 작업이 Micrometer Observation을 하나씩 만들고, Observation 하나에서 지표(타이머)와 스팬이 함께 나온다. 이 스타터는 그 결과를 OpenTelemetry SDK로 넘겨 OTLP로 내보내도록 묶어 준다. 실제 트레이스를 열어 보면 스팬의 계측 라이브러리는 `org.springframework.boot` 4.2.0이고, SDK는 `opentelemetry` 자바 1.68.0으로 찍힌다(뒤의 카드 등록 트레이스 캡처). 만드는 건 Spring이고 실어 나르는 건 OTel이다.

라이브러리 방식을 고른 대가는 '빈 곳은 직접 채운다'였다. Boot가 기본으로 계측하지 않는 곳에서는 아무것도 나오지 않는다. 뒤에서 하나씩 나오지만 PG 호출(OpenFeign), SQL, 로그가 그랬다.

### LGTM은 받는 쪽 넷, 여기에 하나 더

LGTM은 Grafana Labs의 오픈소스 관측 스택 머리글자다. Loki(로그), Grafana(화면), Tempo(트레이스), Mimir(지표). 코드 리뷰의 그 LGTM과 글자가 같다.

`grafana/otel-lgtm`은 이걸 컨테이너 하나에 담은 이미지다. 맨 앞의 OTel Collector가 OTLP를 받아 지표는 Prometheus(이 이미지에서는 Mimir 대신 Prometheus를 쓴다), 트레이스는 Tempo, 로그는 Loki로 나눠 보낸다. 프로파일을 받는 Pyroscope와, 이 넷을 한 화면에서 조회하는 Grafana도 같이 들어 있다. README가 밝히듯 개발·데모용이고 운영용이 아니다.

이 프로젝트에서 붙인 그림은 이렇다.

```
 whik-api (Spring Boot 4.2, JDK 25)          grafana/otel-lgtm (one container)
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

## 붙이기 — 의존성 두 줄이면 끝날 줄 알았다

### 앱 쪽 설정

```kotlin
// apps/api/build.gradle.kts
implementation("org.springframework.boot:spring-boot-starter-actuator")
implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
// 로그를 OTLP로 보내려면 Logback → OpenTelemetry 연결이 따로 필요하다 (Boot 스타터에 없음)
implementation(libs.opentelemetry.logback.appender)
// PG 호출(OpenFeign)의 http.client.requests 지표·클라이언트 스팬. 없으면 Spring Cloud OpenFeign이 계측을 켜지 않는다
implementation("io.github.openfeign:feign-micrometer")
// SQL(JDBC) 스팬: 커넥션 획득~반납(connection), 쿼리(query), 결과 읽기(result-set)
implementation(libs.datasource.micrometer.spring.boot)
```

처음 생각한 건 위의 두 줄이었다. 나머지 세 줄은 스타터가 채워 주지 않는 빈 곳을 메운 것이고, 그중 둘(Feign, SQL)은 '왜 안 나오지'를 겪고 나서야 붙었다.

```yaml
# apps/api/src/main/resources/application.yml (관측 관련만)
spring:
  datasource:
    hikari:
      pool-name: whik-main     # 지표·로그의 pool 태그. 기본 이름(HikariPool-1)은 풀이 여럿이면 구분이 안 된다
server:
  tomcat:
    mbeanregistry:
      enabled: true            # tomcat.threads.* 지표는 Tomcat MBean에서 읽는다
management:
  endpoints:
    web:
      exposure:
        include: health, info, metrics, threaddump   # heapdump는 노출하지 않는다
  otlp:
    metrics:
      export:
        step: 5s               # 기본 1분은 30초짜리 현상을 놓친다. 실험 앱은 1s
  metrics:
    distribution:
      percentiles-histogram:   # p99 같은 분위수를 백엔드에서 계산할 수 있게
        http.server.requests: true
        http.client.requests: true
        hikaricp.connections.acquire: true
  tracing:
    sampling:
      probability: 1.0         # 로컬·측정용. 운영은 트래픽에 맞춰 낮춘다
```

몇 줄은 이유가 있다. Tomcat 요청 스레드 지표는 MBean에서 읽어서 `mbeanregistry`를 켜야 나온다. 지표 내보내기 주기가 기본값 1분이면 25초짜리 장애가 점 하나로 뭉개진다. `percentiles-histogram`을 켜야 백엔드에서 p99를 계산할 수 있다. 그리고 `heapdump` 엔드포인트는 열지 않았다. 이 서버의 힙에는 복호화된 개인정보가 들어 있다. 힙 덤프는 뒤에서 나오듯 `jcmd`로 로컬에서만 뜬다.

OTLP 주소는 적지 않았다. `bootRun`이 compose를 띄우면 Spring Boot가 compose 파일 속 `grafana/otel-lgtm` 이미지를 알아보고 OTLP 주소를 알아서 잡는다. 컨테이너 안에서 도는 실험 앱에서는 이 자동 연결이 동작하지 않아 주소를 직접 줬다.

```yaml
# compose.yaml, 실험 앱(api-exp)
MANAGEMENT_OTLP_METRICS_EXPORT_URL: http://lgtm:4318/v1/metrics
MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT: http://lgtm:4318/v1/traces
MANAGEMENT_OPENTELEMETRY_LOGGING_EXPORT_OTLP_ENDPOINT: http://lgtm:4318/v1/logs
```

여기까지 하고 `bootRun`을 눌렀다. 그리고 하나씩 막혔다.

### bootRun이 compose 파일을 못 찾는다

`No Docker Compose file found in directory ...\apps\api\.`로 기동이 실패했다. bootRun의 작업 디렉터리는 모듈 디렉터리(`apps/api`)이고, Spring Boot의 Docker Compose 지원은 작업 디렉터리에서 compose 파일을 찾는다. `compose.yaml`은 저장소 루트에 있다. 멀티 모듈이면 한 번은 밟는 돌이다.

```kotlin
tasks.bootRun {
    systemProperty("spring.docker.compose.file", rootProject.file("compose.yaml").absolutePath)
}
```

### 키 첫 글자가 `/`면 앱이 안 뜬다

연결을 확인하려고 앱을 몇 번 다시 띄우다가 이상한 일을 겪었다. 같은 명령으로 처음엔 잘 떴는데, 개인정보 암호화 키를 새로 만들어 다시 띄우자 `blindIndexer` 빈 생성이 `Illegal base64 character 3a`로 실패했다. 0x3a는 콜론이다. `openssl rand -base64`가 만든 값에 콜론이 들어 있을 리가 없다.

범인은 Git Bash였다. 새로 만든 키가 하필 `/`로 시작했고, Git Bash(MSYS)는 Windows 프로그램에 넘기는 환경 변수 중 `/`로 시작하는 값을 경로로 보고 `C:/Program Files/Git/...` 꼴로 바꿔 넘긴다. Base64 문자열이 Windows 경로가 되어 들어갔고, 그 경로의 콜론에서 디코딩이 터졌다. `WHIK_X=/abc node -e ...`로 재현해 보니 그대로였다. 키가 `/`로 시작할 때만 터지니 간헐적으로 보였던 것이다.

코드는 고칠 게 없었다. `MSYS2_ENV_CONV_EXCL=WHIK_`로 이 접두사가 붙은 변수만 변환을 끄거나 PowerShell에서 띄우면 된다. 관측과는 상관없는 삽질이지만, Windows에서 Git Bash로 Spring 앱에 Base64 키를 넘기는 분이라면 한 번은 만날 수 있어 적어 둔다.

### PG 호출이 지표에도 트레이스에도 없다

카드를 등록하면 PG에서 빌링키를 받아 온다. 그런데 이 호출의 `http_client_requests_*` 지표가 없고, 트레이스에도 클라이언트 스팬이 없었다. `spring.cloud.openfeign.micrometer.enabled`는 기본값이 true인데도.

Spring Cloud OpenFeign의 Micrometer 연결(`FeignClientsConfiguration.MicrometerConfiguration`)은 `feign-micrometer`가 클래스패스에 있어야 켜진다. 설정값 true는 '있으면 켠다'였지 '없으면 가져온다'가 아니었고, 스타터에는 이 의존성이 없다. `io.github.openfeign:feign-micrometer`(Spring Cloud BOM 기준 13.17)를 넣고 토스 주소를 로컬 가짜 PG로 바꿔 확인했다. 지표가 생겼고, 서버 스팬 아래에 클라이언트 스팬이 붙었고, 가짜 PG가 받은 요청 헤더에 `traceparent`가 들어와 있었다. W3C Trace Context 헤더라 받는 쪽이 이 헤더를 읽으면 같은 트레이스 ID로 이어 붙일 수 있다.

확인한 게 하나 더 있다. 이 계측이 남기는 `http_url` 태그와 스팬 속성은 값이 채워지기 전의 템플릿 URL이다. 빌링 승인이라면 `/v1/billing/{billingKey}`로 남고 실제 빌링키는 들어가지 않는다. feign-micrometer 바이트코드로 먼저 확인했고, 실험 트레이스에서도 `HTTP POST /v1/billing/{billingKey}`로 찍힌 걸 봤다. 빌링키는 이 서비스의 데이터 분류표에서 암호화 대상이다. 반대였다면 트레이스 저장소가 결제 자격 증명 보관함이 됐을 것이다. 이 이야기는 Glowroot에서 다시 나온다.

### SQL 스팬이 없다

트레이스에 HTTP 서버 스팬, 스케줄러 스팬, Feign 스팬은 있는데 SQL 스팬이 없었다. Spring Boot 기본 계측에 JDBC는 없다. 이번에 확인하려는 게 정확히 '커넥션을 얼마나 기다렸고 얼마나 쥐었나'라서 이게 없으면 의미가 반으로 준다.

`datasource-micrometer`(2.3.1)를 붙였다. DataSource를 프록시로 감싸 Micrometer Observation을 만드는 라이브러리라, 다른 계측(HTTP, Feign)과 같은 트레이스·같은 설정 체계로 묶인다. 2.x가 Spring Boot 4.x 라인이고, 4.2.0에서 기동과 스팬을 확인했다. 이 라이브러리가 만드는 스팬 중 `connection`이 이번 일의 주인공이다. 커넥션을 요청한 때부터 풀에 돌려줄 때까지를 한 막대로 그리고, 실제로 받은 시각을 `acquired` 이벤트로 찍는다. 기다린 시간과 쥐고 있던 시간이 한 막대에 다 들어 있다. OpenTelemetry의 JDBC 라이브러리 계측(`opentelemetry-jdbc`)은 비교하지 않았다. 먼저 고른 쪽이 바로 동작해서다.

설정 한 줄은 꼭 명시했다.

```yaml
# 바인드 값에는 암호문·블라인드 인덱스·빌링키 같은 개인정보·결제정보가 들어가므로 남기지 않는다
jdbc:
  datasource-proxy:
    include-parameter-values: false
```

기본값이 false라 안 적어도 같다. 하지만 누군가 디버깅하다 true로 바꾸는 순간 트레이스 저장소에 개인정보가 쌓이므로 의도를 적어 뒀다. 가입·면허·카드 등록 트레이스를 열어 보니 남은 건 `?` 자리표시자 그대로의 SQL, 행 수, 생성된 ID뿐이었고 바인드 값 속성(`jdbc.params`)은 없었다.

### 로그는 따로 이어야 한다

Boot 스타터는 로그를 OTLP로 내보낼 SDK 쪽은 준비해 주지만, Logback에서 그 SDK로 로그를 넘기는 다리는 없다. 어펜더(`opentelemetry-logback-appender-1.0`)를 따로 붙여야 한다.

```xml
<!-- logback-spring.xml -->
<appender name="OTEL" class="io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender">
    <!-- 기동 초반, SDK가 연결되기 전 로그를 이만큼 보관했다가 보낸다 -->
    <numLogsCapturedBeforeOtelInstall>1000</numLogsCapturedBeforeOtelInstall>
    <!-- 스레드 이름: 어느 풀(tomcat, task, scheduling)에서 찍힌 로그인지 구분한다 -->
    <captureExperimentalAttributes>true</captureExperimentalAttributes>
</appender>
```

어펜더는 Logback이 만들고 OpenTelemetry SDK는 Spring이 만든다. 둘을 이어 주는 빈이 하나 필요하다.

```kotlin
@Configuration(proxyBeanMethods = false)
class OpenTelemetryLoggingConfig {
    @Bean
    fun openTelemetryAppenderInstaller(openTelemetry: OpenTelemetry): InitializingBean =
        InitializingBean { OpenTelemetryAppender.install(openTelemetry) }
}
```

Logback은 Spring 컨텍스트보다 먼저 뜬다. 연결 전에 찍힌 기동 로그는 어펜더가 모아 두었다가 연결 뒤에 보내고, Loki에서 기동 초반 로그까지 들어온 걸 확인했다. 로그가 수집기를 거쳐 Loki에 쌓인다는 건 '개인정보를 로그에 남기지 않는다'는 규칙이 이제 콘솔이 아니라 저장되는 데이터에 걸린다는 뜻이기도 하다.

### 테스트에서 끄는 키가 deprecated, 그것도 error 레벨

테스트에는 받을 수집기가 없으니 내보내기를 꺼야 한다. 그런데 `management.otlp.tracing.export.enabled`, `management.otlp.logging.export.enabled`는 Boot 4에서 deprecated이고 레벨이 warning이 아니라 error다. Spring Boot 설정 메타데이터에서 error 레벨은 '이 키는 더 이상 바인딩되지 않는다'는 뜻이다. 그 설명대로라면 이 키를 적어 두고 끈 줄 알아도 내보내기는 꺼지지 않는다. 새 키로 썼다.

```yaml
# apps/api/src/test/resources/config/application.yml
management:
  otlp:
    metrics:
      export:
        enabled: false
  tracing:
    export:
      otlp:
        enabled: false
  logging:
    export:
      otlp:
        enabled: false
```

### 방금 보낸 30건이 rate()에 안 잡힌다

앱을 다시 띄우고 주변 조회를 30건 보낸 뒤 `histogram_quantile(0.99, ... rate(...[2m]))`를 조회했더니 NaN이 나왔다. 30건을 더 보내자 그제야 값이 나왔고, `increase(...[3m])`는 약 36(외삽값)으로 두 번째 30건만 반영했다. 첫 30건은 어디 갔을까.

Micrometer가 OTLP로 보내는 지표는 누적(cumulative)값이다. 새로 생긴 시계열의 첫 샘플이 이미 30이면 Prometheus는 그 앞을 모르니 이걸 증가분으로 보지 않는 것으로 보인다(추정). 처음 찍힌 숫자는 시작점이 될 뿐이다. 평소에는 티가 안 나지만, 실험 도중에 처음 생긴 오류 시계열처럼 '처음 생긴 순간'이 중요한 경우에는 그 오류가 통째로 사라진다.

lgtm의 Prometheus에 기능 플래그 하나를 켰다. OTLP 누적 지표의 시작 시각(`StartTimeUnixNano`)에 0 샘플을 넣어 준다.

```yaml
# compose.yaml, lgtm
PROMETHEUS_EXTRA_ARGS: --enable-feature=created-timestamp-zero-ingestion
```

켜고 나서 스모크 실행에서 처음 생긴 오류 시계열(위치 보고 500 3건, 주변 조회 500 1건)이 `increase()`로 3.0, 1.0으로 잡혀 k6가 센 실패 수와 맞았다. 측정 전 워밍업은 그래도 남겨 뒀다.

### lgtm 기본 JVM 대시보드가 텅 비었다

이미지에 `JVM Overview (OpenTelemetry)` 대시보드가 들어 있어서 반갑게 열었는데 비어 있었다. 패널 질의를 열어 보니 OpenTelemetry 시맨틱 규약의 이름을 기대하고 있었다. `http_server_request_duration_seconds_*`, `jvm_cpu_recent_utilization`, `jvm_memory_used{jvm_memory_type="heap"}`, 그리고 모든 질의에 `instance` 라벨. 우리 앱은 Micrometer 이름(`http_server_requests_milliseconds_*`, `jvm_memory_used_bytes{area, id}`)을 OTLP로 보내고, 시계열에는 `instance` 라벨도 없다(`job`, `service_name`뿐이다).

라이브러리 방식의 대가가 여기서 한 번 더 나왔다. 같은 OTLP로 보내도 이름 체계가 다르면 대시보드는 못 알아본다. OTel 자바 에이전트로 바꾸면 이 대시보드가 채워질 것으로 보이지만 비교하지 않았다. 대시보드는 우리 이름 기준으로 직접 만들었다(`EXP-02 커넥션 풀 고갈`, 패널 17개).

참고로 OTLP → Prometheus 변환에서 이름 끝에 단위가 붙는다. 타이머는 `_milliseconds`, 카운터는 `_total`이다. `hikaricp.connections.acquire`는 `hikaricp_connections_acquire_milliseconds_bucket`이 된다. Micrometer 문서의 이름으로 검색하면 안 나오니 Explore의 Metrics browser에서 먼저 찾는 게 빠르다.

### 대시보드 JSON을 고쳐도 그대로다

PG 패널이 비어 있어 라벨을 고쳤다. `clientName`이 `toss-payments`가 아니라 `com.whik.infrastructure.payment.toss.TossPaymentsClient`였다. 컨테이너 안 파일은 바뀌었는데 Grafana 대시보드는 `updated` 시각까지 그대로였다. 프로비저닝 주기(`updateIntervalSeconds: 10`)로 다시 읽혀야 하는데 읽히지 않았고, 수동으로 다시 읽히는 API는 익명 사용자가 서버 관리자가 아니라서 거부됐다. 원인은 못 찾았다(Windows 바인드 마운트를 의심만 하고 있다). `docker compose restart lgtm`으로 해결했다. 컨테이너를 새로 만드는 게 아니라서 지표·트레이스·프로파일은 남는다.

여기에 Micrometer 히스토그램의 기본 상한(30초) 때문에 50초짜리 반납이 p99 30초로 보인 일까지 있었는데, 그건 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)의 삽질 고백에 적었다.

![또 Cooooool 한척...](../blog-assets/memes/picked/Y319.jpg)

의존성 두 줄로 시작해서 막힌 곳이 아홉 군데였다. 마지막 몇 개는 '이번엔 무슨 이름이 안 맞나' 하고 담담하게 열었다.

## 무엇이 보이나 — 같은 요청을 네 개의 창으로

여기부터는 붙인 도구로 실제로 무엇이 보이는지다. 정상일 때의 화면과, 다음 글에서 재현한 장애(가짜 PG 승인 지연 25초 + 반납 20건 동시 → 커넥션 풀 고갈, 조건 A) 한가운데의 화면을 섞었다. 장애의 원인과 해석은 다음 글 몫이라 여기서는 '이 창에서는 이게 보인다'까지만 적는다.

### 지표 — PromQL 한 줄이면 풀 안이 보인다

![Explore에서 Hikari 대기 요청 조회](../docs/assets/captures/phase03/20261206-otel-prometheus-explore-hikari.png)

위쪽 빨간 상자가 PromQL `hikaricp_connections_pending{job="whik-api-exp"}`, 아래 상자가 1초 간격으로 그린 결과다. 0에 붙어 있던 선이 반납 20건과 함께 수직으로 뛰어 50초 가까이 200 근처에 머물다가 0으로 떨어진다.

커넥션을 기다리는 요청 수가 최대 199까지 올랐다 ([EXP-02](../docs/experiments/EXP-02-pg-call-in-transaction.md)). 로그로는 '느리다'만 알았을 일이 숫자 하나로 보인다. 범례를 보면 라벨은 `job`, `pool`, `service_name` 셋이다. 풀 이름을 `whik-main`으로 붙여 둔 덕에 풀이 여럿이 돼도 구분된다. 대시보드 패널을 만들기 전에는 늘 Explore에서 이렇게 질의부터 해 봤다. 자주 쓴 이름은 이렇다 (Prometheus에 들어온 이름 기준, study-log Phase 3).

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

![정상 주변 조회 트레이스](../docs/assets/captures/phase03/20261206-otel-tempo-trace-nearby.png)

맨 위 상자가 HTTP 서버 스팬(2.55ms), 그 아래 상자가 `connection` 스팬(1.66ms, 커넥션을 받아서 돌려줄 때까지), 그 안 상자가 SQL `query` 스팬이다.

요청 2.55ms 중 커넥션을 쥔 게 1.66ms, 쿼리는 그 안의 350µs다. 평소에는 `connection`과 `query`가 비슷한 자리에 비슷한 길이로 있다. 장애 때는 둘이 극단적으로 벌어진다. 다음 글에서 본 26.3초짜리 주변 조회는 `connection` 스팬이 26.3초 내내 이어지고 실제 쿼리는 1ms도 안 됐다. 쿼리가 느린 게 아니라 커넥션을 못 받았다는 게 스팬 길이만으로 갈린다.

트랜잭션과 외부 호출의 경계도 보인다. 카드 등록은 PG에서 빌링키를 받아 저장하는 요청이다.

![카드 등록 트레이스](../docs/assets/captures/phase03/20261206-otel-tempo-trace-card-registration.png)

위에서부터 첫 트랜잭션 구간의 `connection`(1.91ms), PG 빌링키 발급 Feign 스팬 `HTTP POST`(3.65ms), 두 번째 트랜잭션 구간의 `connection`(8.22ms)이다. 아래 상자는 SQL 스팬 속성으로, `insert into payment_methods (...) values (?,?,...)`처럼 바인드 값 없이 자리표시자만 남았다.

Feign 스팬이 두 `connection` 스팬 사이에 끼어 있다. PG를 부르는 동안 커넥션을 쥐고 있지 않다는 게 코드를 읽지 않고 그림으로 확인된다. 이 그림이 무너져서 `HTTP POST`가 `connection` 안으로 들어가면, 그게 다음 글의 장애다. 트레이스 하나만 열면 PG 호출이 트랜잭션 밖에 있는지 확인할 수 있다는 것, SQL 스팬을 붙인 가장 큰 이유가 이거였다. 오른쪽 속성의 `Library Name: org.springframework.boot 4.2.0`과 `telemetry.sdk.name: opentelemetry`가 앞에서 말한 '만드는 건 Spring, 실어 나르는 건 OTel'이다.

### 로그 — trace_id 한 번 클릭

![로그에서 트레이스로](../docs/assets/captures/phase03/20261206-otel-loki-log-trace-link.png)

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

![CPU 플레임 그래프](../docs/assets/captures/phase03/20261206-otel-pyroscope-flame-cpu.png)

CPU 프로파일이다. 왼쪽 상자가 함수별 CPU 시간 표, 오른쪽 맨 위 상자가 플레임 그래프(막대 폭이 CPU 시간, 아래로 갈수록 호출 깊이)이고, 그래프 안 왼쪽 상자가 JIT 컴파일(C2), 오른쪽 큰 상자가 요청 처리(Tomcat → Spring → Hibernate)다.

CPU 프로파일은 CPU를 누가 태우는지를 보여 준다. 그런데 커넥션 풀이 고갈되면 요청 스레드 대부분이 `ConcurrentBag.borrow`에 파킹돼 CPU를 거의 쓰지 않는다. 실제로 막혀 있는 동안 앱 CPU는 2코어 기준 200% 중 5~35%였다 ([DIAG-01](../docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md)). CPU 플레임 그래프는 이 장애를 한가한 서버로 그린다. wall 프로파일은 기다린 시간도 센다. 같은 장애를 wall로 보면 반납 후 60초 동안 커넥션 대기가 2.63시간, PG 호출이 7.70분으로 화면을 덮는다(모든 스레드의 합). 그 캡처는 다음 글에 있다.

### 장애 한가운데의 대시보드

![장애 중 JVM 스레드 상태](../docs/assets/captures/phase03/20261206-P13-grafana-exp02-jvm-threads-A.png)

EXP-02 대시보드의 JVM 스레드 상태 패널이다. 빨간 상자(반납 20건부터 약 55초) 안에서 빨간 선 timed-waiting이 200 위로 뛰고, 파란 선 runnable은 바닥에서 거의 움직이지 않는다.

스레드는 200개 넘게 살아 있는데 일하는 건 한 줌이다. 앞의 CPU 이야기를 지표로 본 그림이다. 창마다 보이는 깊이가 다르다. 지표는 '무언가를 기다리고 있다'까지, 트레이스는 '무엇을 기다리나'(커넥션)까지, 스레드 덤프와 wall 프로파일은 '코드 어디서'(`ConcurrentBag.borrow`)까지 알려 준다. 창 하나로는 원인이 안 나오고 넷을 겹쳐야 나온다. 이 순서대로 장애를 따라간 기록이 [다음 글](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)이다.

## 그럼 객체는? — Datadog처럼 '무엇이 쌓이는지' 보고 싶었다

장애를 재현하고 나서 질문이 하나 더 생겼다. Datadog이나 WhaTap은 어떤 객체가 쌓이는지 실시간으로 보여 준다는데, 이 스택으로도 되나. 컨테이너 안에서 도는 실험 앱을, 그것도 장애 한가운데에서 보고 싶었다. VisualVM 같은 데스크톱 도구는 이번에 써 보지 않았다.

질문을 쪼개 보니 둘이었다.

| 질문 | 도구가 답하는 방식 |
|---|---|
| 무엇을 많이 할당하나 (할당 속도) | 할당을 표본으로 떠서, 어느 코드가 할당했는지 |
| 무엇이 살아남아 쌓이나 (보유) | 살아 있는 객체를 세서, 클래스별 개수와 누가 붙잡고 있는지 |

둘은 다른 질문이다. 요청마다 큰 배열을 만들고 바로 버리는 코드는 첫 번째에서 1등이지만 두 번째에서는 보이지 않는다. 누수는 두 번째 질문이다. 이걸 섞으면 도구를 잘못 고르는데, 처음에 실제로 그랬다. 메모리 관측 실행은 모두 결과를 흔들 수 있어서 공식 측정과 따로 돌렸다 ([DIAG-02](../docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md)).

### 출발점 — Old Gen이 안 내려온다

Prometheus JVM 지표부터 봤다 (조건 A 공식 3회, D는 정상 코드).

| 지표 | 반납 전 30초 | 고갈 56초 | 회복 뒤 60초 | D |
|---|---|---|---|---|
| G1 Old Gen 사용량 최대 | 121.5~123MB | 165~172.5MB | 161.7~169MB | 123 → 143~145 → 141~143MB |
| Old로 승격된 양 | 14.5~16.5MB | 42.5~51MB | 0~0.4MB | 20.8~23.6MB (고갈 구간) |
| GC 멈춤 최대 | 15~17ms | 29~85ms | 11~14ms | 7~21ms |

장애가 끝났는데 Old Gen이 내려오지 않는다. 그래프만 보면 누수다. 하지만 G1은 Old 점유율이 기준(IHOP)을 넘어야 동시 마킹과 혼합 GC를 한다. 회복 뒤 승격이 0에 가깝다는 건 새로 Old로 가는 게 없다는 뜻이고, Old가 그대로인 건 '살아 있어서 남았다'일 수도 '죽었는데 아직 안 치웠다'일 수도 있다. 지표로는 둘을 가를 수 없다. 살아 있는 객체를 직접 세야 한다.

### Pyroscope 할당 프로파일 — 클래스 이름이 없다

이미 Pyroscope가 붙어 있으니 할당 프로파일부터 켰다. 실행 스크립트 스위치(`EXP_ALLOC=1`)가 에이전트에 아래 값을 넘긴다.

```yaml
PYROSCOPE_PROFILER_ALLOC: 512k   # 약 512KB 할당마다 표본 하나
PYROSCOPE_ALLOC_LIVE: "true"     # 내보낼 때 아직 수거되지 않은 표본만 따로 남긴다
```

![조건 A의 할당 프로파일](../docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-A.png)

A(풀 고갈)의 반납 후 60초 할당 프로파일이다. 빨간 상자 1위 `java/lang/reflect/Method.copy`는 할당한 메서드이지 할당된 클래스가 아니다. 2위는 SQL 스팬 계측(datasource-proxy)이 컨텍스트 객체를 만드는 곳이다.

![조건 D의 할당 프로파일](../docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-D.png)

같은 부하의 D(정상 코드)다. 상자 안 1·2위가 A와 같고 플레임 그래프 모양도 거의 같다.

기대한 건 `byte[]` 몇 MB, `Request` 몇 개 같은 클래스 목록이었다. 그런데 맨 끝 프레임이 `Method.copy`다. 소스를 따라가 보니 async-profiler는 할당 이벤트에 클래스를 기록하고 자기 플레임 그래프에서는 그 클래스를 맨 끝 프레임으로 그린다. 그런데 Pyroscope가 이를 변환할 때 쓰는 Grafana `jfr-parser`는 스택만 쓰고 클래스 필드를 쓰지 않는다. 같은 시간의 JFR `allocation-by-class`는 클래스(`java.lang.reflect.Method`)를 보여 준다.

A와 D의 모양이 거의 같았던 것도 짚어 둘 만하다. 요청 처리가 73~86%, OTel 내보내기가 10~14%로 비슷했다. 고갈이 드러난 신호는 모양이 아니라 양이었다. A는 반납 전 30초 512MB → 고갈 앞 30초 156.5MB → 뒤 30초 1,318.5MB로 줄었다가 몰렸고, D는 823~927MB로 일정했다. 막혀 있는 동안은 할당할 일도 없다가, 풀리자 밀린 요청을 한꺼번에 처리한 것이다.

live 프로파일은 더 기묘했다.

![조건 A의 live 프로파일](../docs/assets/captures/phase03/20261206-P13-pyroscope-exp02-live-A.png)

고갈 중 '아직 살아 있는 할당 표본' 1위(빨간 상자)는 `io/pyroscope/vendor/okio/Segment.<init>`, Pyroscope 에이전트가 프로파일을 올릴 때 쓰는 버퍼다.

쌓이는 객체를 찾으러 들어갔더니 1위가 관찰자 자신이었다. live는 '프로파일 세션이 끝날 때까지 수거되지 않은 표본'인데, Pyroscope 에이전트는 10초마다 프로파일러를 멈추고 내보낸 뒤 다시 시작한다(v2.9.2 소스). 그러니 live는 '지난 10초 안에 할당돼 아직 안 치워진 것'이고, 고갈 내내 붙잡혀 있던 오래된 객체는 다음 세션에서 사라진다. 내보내기 직전에 만든 업로드 버퍼가 1위인 건 그래서 이상하지 않다. 구간별 표본 수도 225~86,805로 크게 흔들렸다(원인 미확인).

Datadog Live Heap도 원리는 비슷하다. 둘 다 JVMTI `SampledObjectAlloc`으로 할당 표본을 받고, 약한 참조로 그 객체가 아직 살아 있는지 추적한다(Datadog 문서에는 원리 설명이 없어 소스로 확인했다). 차이는 세션 길이로 보이는데, Datadog이 표본을 세션을 넘어 계속 추적하는지는 확인하지 못했다.

Pyroscope 할당 프로파일은 '어느 코드가 할당을 많이 하나'에 맞는 도구다. '무엇이 쌓이나'에는 다른 도구가 필요했다.

### jcmd 히스토그램 — 살아 있는 객체를 시간순으로

가장 원시적인 방법이 가장 확실했다. `jcmd <pid> GC.class_histogram`은 Full GC를 요청한 뒤 살아 있는 객체를 클래스별로 센다. `-all`을 주면 GC 없이 수거 전 쓰레기까지 세는데, 질문이 '무엇이 붙잡혀 있나'라서 기본값을 썼다. 반납 시각 기준 정해진 초마다 찍게 했다.

```bash
EXP_HISTO=-5,5,20,40,90,140 experiments/exp02-pg-in-tx/run.sh A   # 반납 기준 초마다 jcmd GC.class_histogram
node experiments/exp02-pg-in-tx/histo-diff.mjs <run>               # 많이 늘어난 클래스 표
```

결과다 (관찰 실행, 텍스트 근거 [histogram-A](../experiments/exp02-pg-in-tx/results/memory/histogram-A-20261206-171542.txt), [histogram-D](../experiments/exp02-pg-in-tx/results/memory/histogram-D-20261206-171952.txt), 힙 합계의 A는 덤프를 뜬 실행).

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

부하가 끝나자 A의 살아 있는 힙은 반납 전 크기로 돌아왔다. 늘어난 객체는 모두 상한이 있는 설정값에 묶여 있었다. 처리 중 요청과 요청 스레드는 `server.tomcat.threads.max`(200)에서 멈췄다. 처리기(Processor)는 끝난 뒤에도 Tomcat 처리기 캐시(기본 200)에 남아 +140초에도 200개지만 그 이상 자라지 않는다. 대기 칸은 개수가 많아도 칸 하나가 수십 바이트다.

수상한 건 열린 연결이었다. D에서도 A와 똑같이 2,000개 가까이 늘었다. 이건 뒤의 MAT에서 다시 나온다.

이 방법의 비용도 적어 둔다. 찍을 때마다 Full GC가 139~164ms 걸렸다. 뒤에서 보겠지만 이게 결과를 흔든다.

### Glowroot — 장애 한가운데서 열리는 힙 히스토그램

jcmd는 정확하지만 '찍어 두고 나중에 본다'다. 장애 중에 화면으로 바로 보고 싶어서 Glowroot를 꺼냈다. 에이전트 하나에 웹 UI가 내장된 오픈소스 APM이다. 최신 정식 릴리스 0.14.8이 Boot 4.2·Spring 7·JDK 25에서 문제없이 떴고, 기동 시간은 11.3~12.8초에서 15.4~16.5초로 늘었다. JDK 25 대응은 0.14.8에서 처음 생긴 게 아니라 0.14.5부터 이어져 온 것이었다.

```bash
EXP_GLOWROOT=1 experiments/exp02-pg-in-tx/run.sh A   # JDK_JAVA_OPTIONS=-javaagent:/opt/glowroot/glowroot.jar, UI는 http://localhost:4000
```

![반납 25초 전 힙 히스토그램](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-before-A.png)

반납 25초 전 JVM → Heap histogram 화면이다. 빨간 상자의 `byte[]`가 56.3MB(56,270,720바이트)다.

![반납 15초 뒤 힙 히스토그램](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-peak-A.png)

반납 15초 뒤 같은 화면이다. 위 상자의 `byte[]`가 93.2MB로 늘었고, 아래 상자의 `char[]`(요청 처리기의 문자 버퍼)가 7.3MB로 상위 목록에 올라왔다.

반납 전 `byte[]`가 56.3MB인 건 jcmd로 본 다른 실행(31.5MB)보다 크다. Glowroot 에이전트 자신도 힙을 쓰기 때문으로 본다(다른 실행끼리 비교라 추정). 필터 칸에 클래스 이름 일부를 넣으면 그 안에서 다시 고른다.

![Tomcat 클래스만 걸러 본 힙 히스토그램](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-tomcat-peak-A.png)

`org.apache.`로 걸렀다. 위 상자가 열린 연결(`NioSocketWrapper` 1,960개), 아래 상자가 스레드를 기다리며 작업 큐에 든 요청(`SocketProcessor` 758개)이다.

![Queue로 걸러 본 힙 히스토그램](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-queue-peak-A.png)

`Queue`로 걸렀다. 위 상자가 Tomcat 작업 큐의 칸(`LinkedBlockingQueue$Node` 794개), 아래 상자가 Hikari에서 커넥션을 기다리는 칸(`LinkedTransferQueue$DualNode` 197개)이다.

실행은 다르지만 Hikari 대기 칸 197개는 앞에서 Prometheus로 본 대기 요청 최대 199와 거의 같다. 지표가 '199개가 기다린다'고 말한 걸 힙에서는 기다리는 자리로 다시 본 셈이다. Tomcat 작업 큐의 794칸은 지표에는 없던 숫자다. 다음 글에서 k6가 본 최악 지연(45.5초)이 서버 지표(30초)보다 15초 긴 이유를 Tomcat 작업 큐 대기로 추정했는데, 큐 길이를 내보내는 지표가 없어 직접 재지 못했다. 그 큐가 힙에서는 보였다.

Glowroot에서 가장 반가웠던 건 장애 중에도 UI가 응답했다는 점이다. 요청 스레드 200개가 다 막힌 반납 +15초에 히스토그램과 스레드 덤프를 열 수 있었다. Glowroot UI는 Tomcat이 아니라 자체 Netty 서버에서 돈다. actuator 스레드 덤프는 같은 Tomcat 요청 스레드를 쓰는 탓에 +20초에 요청한 덤프가 51.8초에 찍혔다. 장애 때는 진단 창구가 서비스와 다른 문을 쓴다는 게 생각보다 크다.

![장애 중 Glowroot 스레드 덤프](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-thread-dump-peak-A.png)

장애 중에 연 Glowroot 스레드 덤프다. 실행 중인 트랜잭션(`/experiments/rentals/18/return`)과 그 스레드를 짝지어 보여 주고, 스택은 `feign.SynchronousMethodHandler`를 거쳐 PG 응답을 기다리는 소켓 읽기(`NioSocketImpl.timedRead`)에 있다.

트랜잭션 화면은 시간을 타이머별로 쪼개 준다.

![반납 트랜잭션의 시간 분해](../docs/assets/captures/phase03/20261206-P13-glowroot-exp02-transaction-return-A.png)

반납 트랜잭션의 1분 집계다. 위 상자가 PG 호출(`http client`, 25,006ms), 아래 상자가 커넥션 획득 대기(`jdbc get connection`, 12,572ms)다. SQL을 실제로 실행한 시간은 그 아래 수십 ms다.

반납 평균 37.6초가 PG 25.0초와 커넥션 대기 12.6초로 갈린다. 같은 화면에서 주변 조회는 평균 2.09초 중 2.08초가 `jdbc get connection`이었다. 트레이스의 `connection` 스팬이 요청 하나씩 보여 주던 걸 Glowroot는 엔드포인트 평균으로 보여 준다. 이 화면까지 보고 나니 Glowroot 하나로 다 되겠다 싶었다. 그런데.

### Glowroot의 기본값은 전부 적고 있었다

Glowroot는 기본 설정으로 JDBC 바인드 값을 전부 기록한다(`captureBindParametersIncludes: [".*"]`). 요청 파라미터도 비밀번호·토큰 같은 몇 가지만 가리고 전부 기록한다(`captureRequestParameters: ["*"]`). 이 서버의 바인드 값에는 개인정보 암호문, 블라인드 인덱스, 빌링키가 들어간다. 실험 이미지의 설정 파일로 둘 다 껐다.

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

껐는데도 남는 게 있었다. 느린 트레이스 상세의 `Request query string`에는 주변 조회의 `lat=…&lng=…`, 즉 이용자 위치가 그대로 있었다. HTTP 클라이언트 항목에는 PG 호출의 전체 URL `POST http://wiremock-pg:8080/v1/billing/<빌링키>`가 있었다.

![입틀막](../blog-assets/memes/picked/Y342.png)

feign-micrometer가 템플릿 URL(`{billingKey}`)을 남기는 걸 보고 안심하고 있었는데, 에이전트는 값이 채워진 URL을 그대로 적는다. 두 플러그인 설정(`glowroot.plugins.json`)을 뒤져 봤지만 이걸 끄는 속성은 찾지 못했다. 실험 값이 가짜(`bk_exp_…`, 서울시청 좌표)라 다행이었고, 이 화면은 캡처에 담지 않았다. 운영에 쓰려면 플러그인을 확장하거나 다른 수집 경로가 필요하다. 에이전트 APM을 붙일 계획이라면 기본 설정이 무엇을 기록하는지부터 열어 보시기를.

### 힙 덤프 + MAT — 1위가 수상하다

'누가 붙잡고 있나'는 히스토그램으로는 안 나온다. 힙 덤프를 떠서 Eclipse MAT로 열었다. 반납 +20초 무렵 `jcmd GC.heap_dump`로 250MB를 뜨는 데 1.735초 동안 멈췄다.

MAT는 GUI 도구지만 리눅스 컨테이너에서 headless로 돌렸다. 스크립트 `ParseHeapDump.sh`는 네이티브 런처를 부르는데 컨테이너에는 GTK가 없어서, equinox 런처 jar를 java로 직접 실행했다. MAT 1.17.0은 Java 21 이상이 필요하다. 파싱에 1분 24초가 걸렸고 결과는 HTML 리포트로 나온다. OQL도 명령줄에서 돌릴 수 있다.

```bash
experiments/exp02-pg-in-tx/mat.sh <run>/heap-return+20s.hprof     # Leak Suspects, System Overview, Top Components
experiments/exp02-pg-in-tx/mat.sh <덤프> '-command=oql "SELECT q.count.value FROM org.apache.tomcat.util.threads.TaskQueue q"' org.eclipse.mat.api:query
```

![MAT Leak Suspects](../docs/assets/captures/phase03/20261206-P13-mat-exp02-suspects-A.png)

위 상자는 덤프 시점의 살아 있는 힙 122.9MB(덤프는 Full GC 뒤에 뜬다), 아래 상자가 Problem Suspect 1이다. `NioEndpoint$NioSocketWrapper` 1,996개가 34.3MB, 살아 있는 힙의 26.6%를 쥐고 있다.

Tomcat 소켓 래퍼 2,000개가 힙의 4분의 1이다. 장애 중에 연결이 쌓여 풀리지 않는다, Tomcat 소켓 누수다. 리포트 제목까지 'Leak Suspects'이니 그럴듯하다.

![의심의 눈초리](../blog-assets/memes/picked/Y220.png)

연결 1,996개에 연결당 byte[] 약 16.5KB(7,190개, 32.9MB). 이 숫자는 어디서 봤다. k6는 시나리오마다 VU 1,000개를 미리 만들고, VU마다 keep-alive 연결을 하나씩 연다. 주변 조회와 위치 보고 두 시나리오면 2,000개 남짓이다. 그리고 앞의 jcmd 히스토그램에서 D(정상 코드)도 `NioSocketWrapper`가 960에서 2,000 가까이 똑같이 늘었다가 부하가 끝나자 0이 됐다.

누수가 아니라 부하 도구가 열어 둔 연결이었다. D와 비교하지 않았으면 'Tomcat 소켓 누수 발견'이라고 적을 뻔했다. 연결 수에는 상한도 있다(`server.tomcat.max-connections`, Boot 4.2 기본 8,192). Leak Suspects는 가장 큰 덩어리를 보여 줄 뿐이고, 그게 누수인지는 비교 대상이 정한다.

![MAT Top-Level Dominator Classes](../docs/assets/captures/phase03/20261206-P13-mat-exp02-dominator-A.png)

Top-Level Dominator Classes다. 맨 위 상자가 연결 1,996개(34.3MB, 26.6%), 가운데 두 상자가 처리 중 요청 200개(`Response`, `Request`), 맨 아래 상자가 요청 스레드 202개(`TaskThread`)다.

A에만 있는 증가분은 여기 있다. 처리 중 요청 200개의 `Request`·`Response`·입출력 버퍼를 합쳐 약 12.5MB(요청당 약 62KB), 그리고 요청 스레드 202개다. OQL로 몇 군데를 더 셌다. Tomcat 작업 큐(`TaskQueue`)의 `count`는 594, 그 큐가 쥔 메모리는 28,776바이트였다. Hikari `ConcurrentBag`의 `waiters`는 191. OTel 스팬 배치 큐(`BatchSpanProcessor`)는 8,896바이트로, 막힌 요청은 스팬이 끝나지 않아 큐에 들어가지도 않는다. 줄은 길었지만 줄 선 자리 하나하나는 가벼웠다.

### JFR — 클래스 이름은 여기 있었다

JDK에 기본으로 있는 JFR(`jcmd JFR.start settings=profile path-to-gc-roots=true`)도 켜 봤다. JDK 25의 `jfr view`로 바로 표를 뽑을 수 있다.

```bash
docker run --rm -v "$(pwd -W)/<run>:/r" eclipse-temurin:25.0.5.1_2-jdk-noble jfr view allocation-by-class /r/exp02.jfr
```

`allocation-by-class` 1위는 `java.lang.reflect.Method`(12.37%)였다. Pyroscope에서 `Method.copy`라는 메서드로만 보이던 것의 클래스가 여기 있다. `allocation-by-thread` 1위는 `BatchSpanProcessor_WorkerThread-1`(9.50%), OTel 스팬을 내보내는 스레드다. 관측하는 비용도 할당 상위에 오른다. `memory-leaks-by-class`(OldObjectSample 기반)의 누수 후보는 `Http11Processor`, `MessageBytes`, `char[]`, `SocketBufferHandler`, 고갈 중에 만든 Tomcat 처리기와 버퍼였다. MAT와 같은 결론이다. 다만 GC 루트 경로는 `path-to-gc-roots=true`를 줬는데도 `N/A`로 나왔다(원인 미확인).

### 누수가 아니라 적체였다

풀 고갈 동안 힙에 늘어난 건 세 묶음이었다 (DIAG-02).

| 무엇 | 크기 | 무엇이 묶나 |
|---|---|---|
| 열린 연결마다의 소켓 버퍼 | 연결당 약 16.5KB, 1,996개 34.3MB | 연결 수. 이번에는 k6 VU 수가 정했고 A·D가 같다. 상한 `max-connections` 8,192 |
| 처리 중 요청의 처리기·버퍼 + 요청 스레드 | 약 12.5MB + 스레드 202개 | `threads.max` 200 |
| 기다리는 요청의 칸 (Tomcat 작업 큐, Hikari 대기) | 594~984칸, 191칸. 합쳐서 수십 KB | Tomcat 큐는 기본 상한이 `Integer.MAX_VALUE`라 실제로는 연결 수가 묶는다 |

부하가 끝나자 살아 있는 힙은 113.8MB → 149.8MB → 114.2MB로 반납 전 크기로 돌아왔다. Old Gen 그래프가 안 내려온 건, 고갈 중 오래 산 요청 객체가 Old로 승격됐고(42.5~51MB) 그 뒤 G1이 Old를 치울 계기가 없었기 때문으로 본다. Full GC를 강제한 히스토그램에서는 빠진다. G1 로그로 직접 확인하지는 않았다(추정).

메모리는 응답 시간이 길어진 만큼 늘었다. 같은 도착률에서 응답이 길어지면 동시에 열려 있는 요청이 는다(리틀의 법칙). 누수는 원인이 사라져도 계속 자라고, 적체는 원인이 사라지면 빠진다. 이번 건 빠졌다. 하나 못 본 것도 있다. 요청 스레드 12 → 202개의 스레드 스택은 힙 밖이라 어느 도구에도 나오지 않았다. NMT를 켜야 보이는데 켜지 않았다(미확인).

### 관측 도구도 환자를 건드린다

도구를 하나씩 켤 때마다 공식 측정과 비교해 봤다. 메모리 관측은 공짜가 아니었다 (DIAG-02, 관찰 실행은 각 1회).

| 켠 것 | 조건 | 반납 p50 | 주변 조회 p99 | 획득 시간 초과 | 판단 |
|---|---|---|---|---|---|
| 없음 (공식 3회) | A | 25.0s | 43.8s | 8 (7~9) | 기준 |
| 히스토그램 5번 + JFR | A | 25.0s | 39.4s | 0 | 흔들림. Full GC가 대기 순서를 바꾼 것으로 추정 |
| Glowroot | A | 25.0s | 44.3s | 8 | 장애 모양은 같음 |
| 없음 (공식 3회) | D | 23ms | 8.3ms | 0 | 기준 |
| Pyroscope alloc 512k + live | D | 57ms | 13.0ms | 0 | 흔들림. 짧은 요청 지연이 1.5~2.5배 |
| 히스토그램 6번 | D | 20ms | 102.7ms | 0 | 흔들림. Full GC(139~164ms)가 p99에 그대로 나온다 |
| Glowroot | D | 39ms | 9.0ms | 0 | 쓰기 요청이 1.6배 안팎 느려짐 |

수십 초짜리 장애는 관측 도구로 가려지지 않는다. A는 무엇을 켜도 주변 조회 p99가 40초 안팎이었다. 하지만 정상 경로의 ms 단위 지연은 흔들린다. 히스토그램을 켠 D의 주변 조회 p99는 8.3ms에서 102.7ms가 됐다. 그래서 메모리 관측을 켠 실행은 관찰용으로만 쓰고 공식 수치에는 섞지 않았다. 한 실행에 도구를 다 켜지 않고 도구별로 실행을 나눈 것도 같은 이유다. 다 켜면 무엇이 결과를 흔들었는지 가를 수 없다.

### 그래서 '무엇이 쌓이나'는 무엇으로 보나

| 알고 싶은 것 | 이번에 맞았던 도구 | 비용 |
|---|---|---|
| 힙이 늘고 있나, GC가 힘든가 | Prometheus JVM 지표 | 거의 없음 |
| 어느 코드가 할당을 많이 하나 | Pyroscope alloc (클래스는 JFR `allocation-by-class`) | 짧은 요청 지연이 늘 수 있다 |
| 지금 어떤 클래스가 몇 개 살아 있나 | `jcmd GC.class_histogram` 시계열, Glowroot 힙 히스토그램 | 볼 때마다 Full GC |
| 누가 붙잡고 있나 | 힙 덤프 + MAT (Dominator, OQL) | 덤프 중 멈춤, 덤프 파일에 개인정보 |
| 누수 후보를 싸게 | JFR `memory-leaks-by-class` | profile 설정 비용 (따로 재지 않음) |

상용 APM이 한 화면에서 주는 걸 오픈소스로는 서너 개로 나눠 봐야 했다. Datadog·WhaTap은 써 보지 않아서 직접 비교는 못 한다. 다만 WhaTap 문서도 힙 히스토그램이 GC 전까지 남은 객체를 센다며 시스템 GC 뒤에 보라고 권한다. 어느 도구를 쓰든 살아 있는 것만 세려면 GC가 필요하다는 건 같다.

## 정리 — 무엇을 남기나

관측 기반은 `spring-boot-starter-opentelemetry` + `grafana/otel-lgtm`으로 간다. 앱은 OTLP 하나로 지표·트레이스·로그를 내보내고, 받는 쪽은 나중에 바꿔 끼울 수 있다. Pinpoint는 Boot 4.2 지원과 로컬 구성 문제로 이번에는 뺐다.

라이브러리 방식을 고른 대가는 빈 곳을 직접 채우는 것이었다. PG 호출은 `feign-micrometer`, SQL은 `datasource-micrometer`, 로그는 OTel 어펜더로 따로 붙였고, 기본 JVM 대시보드는 이름이 안 맞아 직접 만들었다. 대신 프레임워크 버전을 에이전트가 따라오기를 기다릴 필요가 없다.

가장 쓸모 있었던 건 `connection` 스팬이다. PG 호출이 커넥션 안에 있는지, 요청이 쿼리가 아니라 커넥션을 기다렸는지가 트레이스 한 장에 그대로 보인다. 개인정보 쪽에서는 도구마다 기본값이 무엇을 기록하는지 열어 봐야 한다는 걸 배웠다. datasource-proxy와 feign-micrometer는 기본이 안전했고 Glowroot는 아니었다.

객체 관측은 질문을 둘로 나눠야 했다. 할당은 Pyroscope, 보유는 히스토그램과 힙 덤프. 그리고 어느 쪽이든 비교 대상 없이 한 장만 보면 틀린다. 힙 덤프 1위였던 k6의 소켓처럼.

남은 일도 적어 둔다. Tomcat 작업 큐 길이를 지표로 내보내는 방법(이번에는 힙에서만 봤다), `@Async` 실행기의 관측 컨텍스트 전파, 스레드 스택을 보는 NMT, 장애 중에도 쓸 수 있는 관리 포트 분리, 그리고 이 선택을 정식으로 비교해 남길 관측 도구 ADR이다.

## 한계

- `grafana/otel-lgtm`은 개발·데모용 단일 컨테이너다. 보존 기간, 고가용성, 접근 제어(지금은 익명 사용자가 Admin)는 다루지 않았다. 운영 구성은 별개 문제다.
- 모든 것이 한 호스트(Windows + Docker Desktop WSL2)에서 돈다. 관측 백엔드도 앱과 같은 머신의 자원을 쓴다.
- 채용 공고는 점핏 태그 조회와 공고 약 8건이 전부다. 0이 '공고 없음'인지 '태그 없음'인지 가를 수 없다.
- SigNoz, Scouter, Elastic APM, OTel 자바 에이전트, OTel JDBC 계측은 띄우거나 비교하지 않았다. Pinpoint·SkyWalking은 문서와 저장소만 봤다.
- Datadog·WhaTap·VisualVM은 써 보지 않았다. Datadog Live Heap과의 원리 비교는 소스와 문서 기준이다.
- 메모리 관측 실행과 도구 영향 비교는 각 1회다.
- 첫 시계열이 `rate()`에 안 잡힌 정확한 원인, Grafana 프로비저닝이 다시 읽히지 않은 이유, Pyroscope live 표본 수가 흔들리는 이유, JFR GC 루트가 `N/A`인 이유는 확인하지 못했다.

## 참고 자료

- OpenTelemetry: [Documentation](https://opentelemetry.io/docs/) (API·SDK·OTLP·Collector 개념)
- Grafana: [docker-otel-lgtm README](https://github.com/grafana/docker-otel-lgtm) (구성 요소, 개발·데모용이라는 안내)
- Spring: [OpenTelemetry with Spring Boot](https://spring.io/blog/2025/11/18/opentelemetry-with-spring-boot/) (Boot 4의 `spring-boot-starter-opentelemetry`), [Spring Boot Reference — Metrics](https://docs.spring.io/spring-boot/reference/actuator/metrics.html), [Configuration Metadata Format](https://docs.spring.io/spring-boot/specification/configuration-metadata/format.html) (deprecation `level`)
- [datasource-micrometer](https://github.com/jdbc-observations/datasource-micrometer) (`connection`·`query`·`result-set` 스팬, `include-parameter-values`)
- Pyroscope: [Java client](https://grafana.com/docs/pyroscope/latest/configure-client/language-sdks/java/), [Profile types](https://grafana.com/docs/pyroscope/latest/configure-client/profile-types/), [pyroscope-java v2.9.2](https://github.com/grafana/pyroscope-java/tree/v2.9.2), [jfr-parser](https://github.com/grafana/jfr-parser)
- async-profiler: [ProfilerOptions](https://github.com/async-profiler/async-profiler/blob/master/docs/ProfilerOptions.md) (`alloc`, `live`)
- Eclipse MAT: [Download (1.17.0, Java 21 이상)](https://eclipse.dev/mat/download/)
- Glowroot: [Releases](https://github.com/glowroot/glowroot/releases) (0.14.5·0.14.8 릴리스 노트)
- JDK 25: [jcmd](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jcmd.html) (`GC.class_histogram`, `GC.heap_dump`, `JFR.start`)
- HikariCP: [GitHub](https://github.com/brettwooldridge/HikariCP) (지표 이름, `ConcurrentBag`)
- Pinpoint: [pinpoint](https://github.com/pinpoint-apm/pinpoint), [pinpoint-docker](https://github.com/pinpoint-apm/pinpoint-docker) (archived). SkyWalking: [skywalking-java releases](https://github.com/apache/skywalking-java/releases). Elastic APM: [Java agent supported technologies](https://www.elastic.co/docs/reference/apm/agents/java/supported-technologies)
- Datadog: [Profile types](https://docs.datadoghq.com/profiler/profile_types/) (Live Heap), [DataDog/java-profiler](https://github.com/DataDog/java-profiler). WhaTap: [인스턴스 성능 분석](https://docs.whatap.io/java/instance-performance-analysis) (힙 히스토그램)
- 이 프로젝트: [study-log Phase 3](../docs/study-log.md), [DIAG-02 힙 분석](../docs/diagnosis/DIAG-02-heap-during-pool-exhaustion.md), [DIAG-01 풀 고갈 진단](../docs/diagnosis/DIAG-01-connection-pool-exhaustion-by-pg-call.md), [EXP-02](../docs/experiments/EXP-02-pg-call-in-transaction.md), [모니터링·진단 가이드](../docs/04-observability-guide.md), [메모리 분석 가이드](../docs/05-memory-analysis-guide.md), [메모리 관측 텍스트 근거](../experiments/exp02-pg-in-tx/results/memory/)

다음 글: [PG가 25초 늦었을 뿐인데 주변 킥보드 조회가 44초 걸렸다 (feat. 커넥션 풀)](https://velog.io/@dygks684/pg-call-in-transaction-connection-pool)
