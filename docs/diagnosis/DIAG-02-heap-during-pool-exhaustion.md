# DIAG-02. 커넥션 풀이 고갈된 50초 동안 힙에는 무엇이 쌓이나 (누수인가, 적체인가)

- Phase: 3 (관련 문제: P13 과부하 보호와 장애 격리, [메모리 분석 가이드](../05-memory-analysis-guide.md) M1·M6)
- 날짜: 2026-12-06
- 관련: [DIAG-01](DIAG-01-connection-pool-exhaustion-by-pg-call.md), [EXP-02](../experiments/EXP-02-pg-call-in-transaction.md)
- 상태: 원인 확인 (누수 아님, 연결·요청 수에 묶인 적체)

> DIAG-01은 "왜 느린가"를 시간(스레드·커넥션)으로 쫓았다. 이 문서는 같은 장애를 **메모리(객체)** 로 다시 본다. 질문은 둘이다.
> (1) 풀 고갈 중에 힙에 무엇이 쌓이고, 장애가 끝나면 빠지는가 (누수 vs 적체). (2) 상용 APM(Datadog, WhaTap)처럼 "지금 어떤 객체가 쌓이는지"를 오픈소스 도구로 볼 수 있는가.
> 이 문서의 실행은 모두 **관찰용**이다. 메모리 관측 도구를 켜면 결과가 흔들리므로(7장) EXP-02 공식 수치에 섞지 않는다.

## 1. 증상

- 사용자의 질문: "Datadog·WhaTap은 어떤 객체가 쌓이는지 실시간으로 보여 주는데, 우리 스택(Grafana LGTM + Pyroscope)으로도 볼 수 있나?"
- 지표에서 본 것 (공식 EXP-02 A 3회, 메모리 관측 끔, Prometheus 1초 수집, [memory-metrics.md](../../experiments/exp02-pg-in-tx/results/memory/memory-metrics.md)):
  - G1 Old Gen이 반납 전 최대 121.5~123MB에서 고갈 중 최대 165~172.5MB로 오르고, 회복 뒤 60초 동안 159~162MB에 머문다 ("마지막 GC 뒤 Old" 기준). D는 같은 구간에 123 → 143~145MB
  - 고갈 56초 동안 Old로 승격된 양: A 42.5~51MB, D 20.8~23.6MB
  - 고갈 중 GC 멈춤 최대: A 29~85ms, D 7~21ms. 할당 속도(`jvm.gc.memory.allocated`)는 A·D 모두 구간과 상관없이 약 17~23MB/s로 거의 같다
- **그래프만 보면 "장애 뒤에도 Old가 안 내려온다 = 누수?"로 읽힌다.** 이것이 이번 진단의 출발점이다

## 2. 첫 신호

| 지표 (Prometheus) | 반납 전 30초 | 고갈 56초 | 회복 뒤 60초 | 비교: D |
|---|---|---|---|---|
| `jvm_memory_used_bytes{id="G1 Old Gen"}` 최대 | 121.5~123MB | 165~172.5MB | 161.7~169MB | 123 → 143~145 → 141~143MB |
| `jvm_memory_used_after_last_gc_bytes{id="G1 Old Gen"}` 구간 끝 | 83~122.5MB | 160.7~168MB | 159.4~161.9MB | 140.3~142.5MB |
| `jvm_gc_memory_promoted_bytes_total` 증가 | 14.5~16.5MB | 42.5~51MB | 0~0.4MB | 20.8~23.6MB (고갈 구간) |
| `jvm_gc_pause_max_milliseconds` 최대 | 15~17ms | 29~85ms | 11~14ms | 7~21ms |
| `jvm_threads_live` 최대 (alloc 관찰 실행) | 51 | 242 | 242 | 52 → 64 |

> 회복 뒤 승격이 0에 가깝고(새로 Old로 가는 것이 없음) Old가 그대로인 것은 **G1이 아직 Old를 치우지 않았다**는 뜻일 수도 있다. G1은 Old 점유율이 IHOP 기준을 넘어야 동시 마킹·혼합 GC를 하므로, Prometheus 지표만으로는 "살아 있어서 남았다"와 "죽었는데 아직 안 치웠다"를 가르지 못한다. 그래서 다음 단계는 **Full GC 뒤 살아 있는 객체**를 직접 세는 것이다.

## 3. 가설과 확인

| # | 가설 | 확인 방법 (도구·쿼리) | 결과 | 캡처·근거 |
|---|---|---|---|---|
| 1 | Old가 내려오지 않는 것은 누수다 (다 쓴 객체를 누가 붙잡고 있다) | `jcmd GC.class_histogram`(살아 있는 객체만, Full GC) 시계열 -5/+5/+20/+40/+90초 + 부하 끝난 뒤 +140초 | **아님**. 살아 있는 힙 합계 114.8 → 138.5 → 151.7 → 153.5 → 151.1MB(+90초, 부하 계속 중)로 올랐다가, k6가 연결을 닫은 뒤(+140초) 114.2MB로 반납 전(113.8MB)과 같아졌다 | [히스토그램 텍스트 A](../../experiments/exp02-pg-in-tx/results/memory/histogram-A-20261206-171542.txt), 아래 4장 표 |
| 2 | 늘어난 것은 "요청을 기다리는 객체"다 (Tomcat 큐, Hikari 대기, 처리 중 요청) | 히스토그램에서 클래스별 개수, MAT OQL | **맞음, 하지만 크기는 작다**. Tomcat 작업 큐 칸(`LinkedBlockingQueue$Node`) 5 → 573(+20초) → 984(+40초) → 5, 큐에 들어간 `NioEndpoint$SocketProcessor` 1 → 768 → 1,179 → 0, Hikari 대기 칸(`LinkedTransferQueue$DualNode`) 7 → 197 → 6. 덤프(+20초)의 TaskQueue `count` 594, retained 28,776바이트. ConcurrentBag `waiters` 191 | `20261206-P13-glowroot-exp02-heap-histogram-queue-peak-A.png`, [MAT 텍스트](../../experiments/exp02-pg-in-tx/results/memory/mat-A-20261206-172332.txt) |
| 3 | 바이트로 가장 큰 것은 처리 중 요청 200개의 버퍼다 | MAT Top-Level Dominator Classes | **절반만 맞음**. 처리 중 요청 200개(`Request` 3.94MB + `Response` 4.99MB + `Http11InputBuffer` 1.76MB + `Http11OutputBuffer` 1.77MB ≈ 12.5MB, 요청당 약 62KB)와 요청 스레드 202개(`TaskThread` 2.64MB)는 맞다. 하지만 **1위는 열린 연결 1,996개의 소켓 버퍼**(`NioSocketWrapper` retained 34.3MB, 살아 있는 힙의 26.6%, byte[] 7,190개 32.9MB ≈ 연결당 16.5KB) | `20261206-P13-mat-exp02-dominator-A.png`, `20261206-P13-mat-exp02-suspects-A.png` |
| 4 | 열린 연결 2,000개는 A의 장애 때문에 생겼다 | 같은 히스토그램을 D(정상 코드)에서 | **아님**. D도 `NioSocketWrapper` 960 → 1,980 → 2,000으로 같이 늘고, byte[]가 32.0 → 48.5MB(+16.5MB)로 는다. k6가 시나리오마다 VU 1,000개를 미리 만들고 VU마다 keep-alive 연결을 하나씩 열기 때문이다 (EXP-02 `PRE_VUS`). 부하가 끝나면(+140초) 0개, byte[] 17.3MB. **부하 도구가 만든 상태이지 앱의 적체가 아니다** | [히스토그램 텍스트 D](../../experiments/exp02-pg-in-tx/results/memory/histogram-D-20261206-171952.txt) |
| 5 | A에만 있는 증가분은 요청 스레드 수에 묶여 있다 (상한 있음) | 히스토그램 A vs D | **맞음**. A에서만 `Http11Processor`·`Request`·`InputBuffer` 3 → 200, `TaskThread` 12 → 202, char[] 0.45 → 6.9MB. D는 22·24에서 멈춘다. 200은 `server.tomcat.threads.max` 기본값이고, 처리기(Processor)는 끝난 뒤에도 Tomcat 처리기 캐시(기본 200)에 남아 +140초에도 200개다 (상한이 있는 캐시) | [히스토그램 텍스트 A·D](../../experiments/exp02-pg-in-tx/results/memory/) |
| 6 | OTel 스팬 배치(BatchSpanProcessor 큐)가 쌓인다 | MAT OQL `BatchSpanProcessor$Worker.queue` retained | **아님**. 큐(jctools `MpscAtomicArrayQueue`) retained 8,896바이트. 막힌 요청은 스팬이 끝나지 않아 큐에 들어가지 않는다. 열린 스팬(`SdkSpan`)은 260 → 773(+5초) → 412 → 259로 요청 수를 따라 오르내린다 | [MAT 텍스트](../../experiments/exp02-pg-in-tx/results/memory/mat-A-20261206-172332.txt) |
| 7 | Feign·PG 응답 버퍼가 쌓인다 | 히스토그램·MAT 상위 목록 | **아님 (보이지 않음)**. PG 호출은 동시에 10건뿐이라 상위 클래스에 나타나지 않는다 | - |
| 8 | 할당 프로파일(Pyroscope alloc)이 "쌓이는 객체"를 보여 준다 | Pyroscope `memory:alloc_in_new_tlab_bytes`, `memory:live` (A vs D) | **아님**. 할당 프로파일은 "누가 할당하나(메서드)"를 보여 준다. A와 D의 모양이 거의 같고(HTTP 요청 처리 73~86%, OTel 내보내기 10~14%), 고갈을 드러낸 신호는 **할당량이 줄었다가 몰리는 것**(A: 반납 전 30초 512MB → 고갈 앞 30초 156.5MB → 뒤 30초 1,318.5MB, D: 823~927MB로 일정)뿐이다. 할당된 클래스 이름은 프레임에 없다 (5장) | `20261206-P13-pyroscope-exp02-alloc-A.png`, `...-alloc-D.png`, `...-live-A.png`, [텍스트](../../experiments/exp02-pg-in-tx/results/memory/) |
| 9 | JFR의 메모리 누수 후보(OldObjectSample)가 같은 결론을 준다 | `jfr view memory-leaks-by-class`, `memory-leaks-by-site` | **맞음 (보조)**. 후보가 `Http11Processor`(할당 위치 `AbstractHttp11Protocol.createProcessor()`), `MessageBytes`, `char[]`(`InputBuffer.<init>`), `SocketBufferHandler.<init>` = 고갈 중에 만든 Tomcat 처리기·버퍼. GC 루트 경로는 `N/A`로 나왔다 (`path-to-gc-roots=true`를 줬는데도, 원인 미확인) | [JFR 텍스트](../../experiments/exp02-pg-in-tx/results/memory/jfr-A-20261206-171542.txt) |

> 틀린 가설도 지우지 않는다. 4번이 가장 중요하다: 덤프의 1위(26.6%)가 **부하 도구의 연결 수**였다. D와 비교하지 않았으면 "Tomcat 소켓 누수"로 잘못 결론 낼 뻔했다.

## 4. 원인

- **무엇이**: 풀 고갈 동안 힙에 늘어난 것은 세 묶음이다.
  1. **열린 연결마다의 소켓 버퍼** (`NioSocketWrapper` → `SocketBufferHandler` → byte[], 연결당 약 16.5KB). 연결 수만큼 늘고 연결이 닫히면 빠진다. 이번 실험에서는 k6 VU 수(약 2,000)가 정했고 A·D 모두 같다. 상한은 `server.tomcat.max-connections`(Boot 4.2 기본 8,192)
  2. **처리 중 요청 200개의 처리기·버퍼** (`Http11Processor`, `Request`, `Response`, 입출력 버퍼, char[] 합계 약 12.5MB) + 요청 스레드 202개. 상한은 `threads.max`(200). 끝난 뒤에도 처리기 캐시와 유휴 스레드로 남지만 그 이상 자라지 않는다
  3. **기다리는 요청의 칸** (Tomcat 작업 큐 594~984칸, Hikari 대기 191칸). 개수는 많아도 칸 하나가 수십 바이트라 합쳐서 수십 KB. Tomcat 큐는 `threads.max-queue-capacity` 기본 `Integer.MAX_VALUE`라 이론상 상한이 없고, 실제로는 연결 수(`max-connections`)가 묶는다
- **누수가 아닌 근거**: 부하가 끝나면 살아 있는 힙이 반납 전과 같아진다 (A 113.8MB → +90초 149.8MB → +140초 114.2MB, D 114.4 → 133.9 → 98.9MB). 늘어난 객체마다 상한이 있는 설정값(연결 수, 스레드 수, 캐시 크기)에 묶여 있다
- **Old가 회복 뒤에도 그대로였던 이유 (2장)**: 고갈 중 오래 살아남은 요청 객체가 Old로 승격됐고(승격 42.5~51MB), 그 뒤 G1이 Old를 치울 계기(IHOP 도달 → 혼합 GC)가 없었다. Full GC를 강제한 히스토그램에서는 빠진다 (추정: G1 동시 마킹 로그로 직접 확인하지 않았다)
- **스레드 스택은 힙 밖이다**: 요청 스레드 12 → 202개. 스레드 스택(기본 예약 1MB, 실제 커밋은 사용량만큼)은 힙 히스토그램에 나오지 않는다. NMT(`-XX:NativeMemoryTracking`)를 켜지 않아 **미확인** (M6)
- **왜 이 조건에서만**: 응답이 막히면 같은 도착률에서 동시에 열린 연결·요청이 늘어난다 (리틀의 법칙: 동시 요청 수 = 도착률 × 응답 시간). 메모리는 "응답 시간이 길어진 만큼" 늘어난 것이고, 응답이 돌아오면 빠진다

## 5. 도구 비교: "어떤 객체가 쌓이는지"를 무엇으로 보나

| 도구 | 보여 주는 것 | 실시간? | 이번 실험에서 본 것 | 비용·부작용 (관찰) | 오픈소스·호환 (관찰) |
|---|---|---|---|---|---|
| **Prometheus JVM 지표** (Micrometer) | 영역별 사용량, 승격, GC 멈춤, 할당 속도 | 예 (1초) | Old 123 → 172MB, 승격 2배, 멈춤 최대 85ms | 거의 없음 | Boot 4.2 기본 |
| **Pyroscope alloc** (`PYROSCOPE_PROFILER_ALLOC=512k`) | **할당한 메서드**의 플레임 그래프 (바이트·개수) | 거의 (10초 업로드) | 할당량이 고갈 앞 30초 156.5MB → 뒤 30초 1,318.5MB. 상위 프레임 `Method.copy`(10.8%), datasource-proxy 경로 41.4%. **할당된 클래스 이름은 프레임에 없다** | D 1회에서 반납 p50 23 → 57ms, 주변 조회 p99 8.3 → 13.0ms (7장) | Pyroscope 자바 에이전트 2.9.2 + JDK 25 동작 |
| **Pyroscope live** (`PYROSCOPE_ALLOC_LIVE=true`) | 할당 표본 중 **업로드 시점(10초마다)에 아직 수거되지 않은 것** | 거의 | 고갈 중 1위가 Pyroscope 에이전트 자신의 업로드 버퍼(`okio/Segment`). 구간별 표본 수가 225~86,805로 크게 흔들린다 (원인 미확인) | alloc과 같음 | 같음 |
| **Glowroot 힙 히스토그램** (0.14.8) | 클래스별 개수·바이트 (UI에서 새로고침마다) | 요청할 때마다 (Full GC) | 반납 +15초에 byte[] 56.3 → 93.2MB, char[] 7.3MB, `LinkedBlockingQueue$Node` 794, `DualNode` 197, `SocketProcessor` 758. **장애 중에도 UI가 응답했다** (Tomcat이 아닌 자체 Netty 서버) | 새로고침마다 Full GC. 에이전트 자신도 힙을 쓴다 (반납 전 byte[]: Glowroot 없는 실행의 jcmd 31.5MB vs Glowroot 화면 56.3MB, 다른 실행끼리라 추정). 기동 11.3~12.8초 → 15.4~16.5초 | 아래 6장 |
| **jcmd `GC.class_histogram`** | 클래스별 개수·바이트 (살아 있는 객체만) | 아니오 (찍을 때) | 4장 표의 시계열 근거 | 찍을 때마다 Full GC 139~164ms (JFR `gc`) | JDK 기본 |
| **jcmd `GC.heap_dump` + Eclipse MAT 1.17.0** | 누가 붙잡고 있나(retained, 지배 트리, GC 루트 경로), OQL | 아니오 (사후 분석) | Leak Suspect 1 = 연결 1,996개 34.3MB(26.6%), 처리 중 요청 200개, OQL로 TaskQueue 594·Hikari waiters 191·OTel 큐 8.9KB | 덤프 1.735초 멈춤(250MB), 파싱 1분 24초. 덤프에 개인정보가 있을 수 있다 | MAT 1.17.0은 Java 21 이상 필요. JDK 25 hprof 파싱 문제없음 |
| **JFR** (`jcmd JFR.start settings=profile`) | 할당 표본(`ObjectAllocationSample`)의 **클래스·스레드·위치**, 누수 후보(`OldObjectSample`), GC | 아니오 (덤프 후 `jfr view`) | `allocation-by-class` 1위 `java.lang.reflect.Method` 12.37%, `allocation-by-thread` 1위 `BatchSpanProcessor_WorkerThread-1` 9.50%, `memory-leaks-by-class` = Tomcat 처리기·버퍼 | profile 설정 + 히스토그램과 함께 돌린 실행이라 따로 재지 못함 | JDK 25 기본 |
| **Datadog** Live Heap / Allocations | 할당 표본 중 **아직 GC되지 않은 객체**(Live Heap), 메서드별 할당 | 예 (연속 프로파일) | 써 보지 않음 (상용) | 문서: 추적 표본 비율로 비용 조절 (`liveheap.sample_percent`), 수치 없음 | 상용. Live Heap은 dd-trace-java 1.61.0부터 리눅스 기본, Java 11+ |
| **WhaTap** 힙 히스토그램·힙 덤프 | 클래스별 객체 수·크기, 힙 덤프 | 요청할 때 | 써 보지 않음 (상용) | 문서: 히스토그램은 GC 전까지 남은 객체도 센다(그래서 시스템 GC 뒤 권장), 덤프는 STW | 상용 |
| **VisualVM** | 실시간 힙·스레드, 샘플러의 메모리 탭 | 예 | 써 보지 않음 | 미검증 | 오픈소스 (미검증) |
| **Eclipse Jifa** | 웹에서 힙 덤프·GC 로그·스레드 덤프 분석 | 아니오 | 시도하지 않음: 마지막 릴리스 0.2.0(2023-10-24), Docker 태그 `0.3.0-SNAPSHOT`·`playground`(2025-02-03). MAT 결과로 충분해 시간 대비 효용이 낮다고 봤다 | - | 오픈소스, 유지보수 활동 적음 |

**원리 비교 (Datadog Live Heap vs Pyroscope live)**

- 둘 다 **할당 표본추출 + 약한 참조로 생존 추적**이다. async-profiler는 JDK 11+에서 JVMTI `SampledObjectAlloc`으로 약 N바이트마다 할당 하나를 표본으로 받고(`alloc=512k`), `live` 옵션이면 표본마다 약한 전역 참조(`NewWeakGlobalRef`)를 들고 있다가 **프로파일을 내보낼 때 아직 수거되지 않은 표본만** 남긴다 (async-profiler `ProfilerOptions.md`: "Retain allocation samples with live objects only (object that have not been collected by the end of profiling session)", 구현은 `src/objectSampler.cpp`). Datadog 자바 프로파일러(ddprof, async-profiler 계열)도 `SampledObjectAlloc` + `NewWeakGlobalRef`/`IsSameObject`로 같은 일을 한다 (DataDog/java-profiler `objectSampler.cpp`, `livenessTracker.cpp`. 문서에는 원리 설명이 없고 소스로 확인)
- **차이는 "세션 길이"다** (일부 추정). Pyroscope 자바 에이전트는 10초마다 프로파일러를 멈추고(`stop`) 내보낸 뒤 다시 시작한다(`ContinuousProfilingScheduler.schedulerTick`, v2.9.2 소스). 그래서 live는 "지난 10초 안에 할당돼 아직 안 치워진 것"이고, 그보다 오래 사는 객체(고갈 내내 붙잡힌 요청 객체)는 다음 세션에서 사라진다. 장시간 쌓이는 누수를 보려면 표본을 세션을 넘어 계속 추적해야 하는데, Datadog Live Heap이 그렇게 하는지는 **미검증**
- **"할당된 클래스"가 안 보이는 것은 Pyroscope 변환 단계 때문이다**. async-profiler는 할당 이벤트에 클래스(`objectClass`)를 기록하고 자체 플레임 그래프에서는 클래스를 맨 끝 프레임으로 그린다. Grafana `jfr-parser`(`pprof/parser.go`)는 스택만 쓰고 클래스 필드를 쓰지 않는다 (소스 확인). Pyroscope 화면의 맨 끝 프레임은 `java/lang/reflect/Method.copy`처럼 **할당한 메서드**다. 같은 기간 JFR `allocation-by-class`는 클래스(`java.lang.reflect.Method`)를 보여 준다
- **결론**: 오픈소스로 "어떤 클래스가 몇 개 쌓였나"를 실시간에 가깝게 보려면 Glowroot 히스토그램(요청 시, Full GC 비용)이나 jcmd 히스토그램을 주기적으로 찍는 방법이 맞고, "누가 붙잡고 있나"는 힙 덤프 + MAT가 맞다. Pyroscope alloc/live는 "어느 코드가 할당을 많이 하나"(M3 같은 할당 속도 문제)에 맞는 도구다

## 6. Glowroot 0.14.8 호환성 (Spring Boot 4.2 / Spring Framework 7 / JDK 25)

- 버전: 최신 정식 릴리스 0.14.8(2026-11-08). 그 뒤 0.14.9-beta.1·beta.2(2026-11-23·28, 새 UI 미리보기, 0.14.4 이후 성능 저하·I/O 과다 수정)가 있지만 베타라 쓰지 않았다. JDK 25 관련 변경은 **0.14.8에서 처음 생긴 것이 아니다**: 0.14.5(2026-03) "better support for jdk25", 0.14.8-beta.3 "Support Java 25 (JEP 512) main methods in weaving", asm 9.10.1 (릴리스 노트)
- 실행 방식: 실험 이미지에 넣고(체크섬 고정), `EXP_GLOWROOT=1`일 때만 `JDK_JAVA_OPTIONS=-javaagent:/opt/glowroot/glowroot.jar`. Pyroscope 에이전트(async-profiler, 바이트코드 변경 없음)와 함께 붙는다

| 확인 항목 | 결과 |
|---|---|
| 기동 | **된다**. `Started ... in 15.4~16.5초` (3회) (Glowroot 없이 11.3~12.8초). 경고: CDS "Sharing is only supported for boot loader classes because bootstrap classpath has been appended", Netty의 `sun.misc.Unsafe::allocateMemory` 폐기 예정 경고, `PreInitializeStorageShutdownClasses - class not found: ...JdbcConnectionBackwardsCompat` |
| Spring MVC 트랜잭션 | **된다**. 이름이 핸들러 패턴으로 묶인다 (`/api/v1/devices/*/reports`, `/experiments/rentals/*/return`, `/actuator/health/**`) |
| 타이머 분해 | **된다**. 반납 평균 37.6초 = `http client` 25.0초 + `jdbc get connection` 12.6초, 주변 조회 평균 2.09초 중 `jdbc get connection` 2.08초 (선택한 시간 범위의 평균). 커넥션 대기가 타이머로 바로 보인다 |
| 느린 트레이스 | **된다** (2회차 실행에서 반납 20건, 주변 조회 185건). 단 아래 개인정보 문제 |
| JVM 화면 | 힙 히스토그램·스레드 덤프 **된다**. 스레드 덤프는 실행 중 트랜잭션과 스레드를 짝지어 보여 준다 |
| 장애 중 UI | **응답했다**. 반납 +15초(요청 스레드 200개가 모두 막힌 때)에 히스토그램·스레드 덤프를 열었다. DIAG-01의 actuator 스레드 덤프가 늦게 찍힌 것과 대조된다 |
| 결과 흔들림 | A 1회는 장애 모양이 같고, D 1회는 반납 p50 23 → 39ms, 위치 보고 p99 22 → 35.7ms (7장) |

**개인정보 (UI에 보이는가)**: 보인다. 캡처에는 담지 않았다.

- JDBC 바인드 값: 기본값 `captureBindParametersIncludes: [".*"]` = 모든 바인드 값을 기록한다. 실험 설정(`infra/experiment/glowroot/config.json`)에서 껐다
- 요청 파라미터: 기본값 `captureRequestParameters: ["*"]`(비밀번호·토큰 등만 가림). 껐다
- **그래도 남는 것**: 트레이스 상세의 `Request query string`(주변 조회 `lat=…&lng=…` = 위치정보)과 HTTP 클라이언트 항목의 **전체 URL**(`POST http://wiremock-pg:8080/v1/billing/<빌링키>`). 빌링키는 데이터 분류표의 암호화 대상(결제 자격 증명)이다. 두 플러그인 설정(`glowroot.plugins.json`)에서 이를 끄는 속성을 찾지 못했다. 우리 Feign 계측(feign-micrometer)은 값이 채워지기 전 템플릿 URL(`/v1/billing/{billingKey}`)을 태그로 쓴다는 것과 다르다 (바이트코드로 확인, Phase 3 진행 로그)
- 실험 값은 가짜(`bk_exp_…`, 서울시청 좌표)다. 운영에 쓰려면 플러그인 확장이나 다른 수집 경로가 필요하다

**Elastic APM 비교 (사용자 전제 수정)**: "Elastic APM은 Boot 4를 지원하지 않는다"는 지금은 맞지 않다. Elastic APM 자바 에이전트 지원 기술 문서에 "Spring Boot ≥ 1.5.x, ≤ 4.x … 4.x since 1.57.1", Spring Web MVC "7.x since 1.57.1"이 있다 (직접 붙여 보지는 않았다). 에이전트 기반 APM이 새 프레임워크 버전을 늦게 따라가는 것은 일반적이지만(Pinpoint는 Boot 4.2 미지원으로 Phase 3에서 제외), Glowroot·Elastic 모두 지금은 따라와 있다.

## 7. 관측 도구가 결과를 흔드는가 (공식 EXP-02 중앙값과 비교, 각 1회)

| 실행 | 켠 것 | 반납 p50 | 주변 조회 p50 | 주변 조회 p99 | 위치 보고 p99 | 획득 시간 초과 | 판단 |
|---|---|---|---|---|---|---|---|
| 공식 A (3회) | 없음 | 25.0s | 3.5ms (3.2~3.5) | 43.8s (43.8~44.3) | 44.0s | 8 (7~9) | 기준 |
| `170812-A-alloc` | alloc 512k + live | 25.0s | 4.1ms | 44.0s | 43.9s | 12 | 장애 모양은 같음. p50이 범위 밖 (1회라 단정 못 함) |
| `171542-A-histo-jfr` | 히스토그램 5번 + JFR | 25.0s | 4.5ms | **39.4s** | 39.5s | **0** | **흔들림**. Full GC(139~164ms) 5번이 대기 순서를 바꿔 시간 초과가 사라졌다 (추정) |
| `172332-A-histo-dump` | 히스토그램 3번 + 힙 덤프(+20초) | 25.1s | 3.6ms | 44.0s | 44.0s | 5 | 범위 근처 |
| `173204-A-glowroot` | Glowroot | 25.0s | 4.1ms | 44.3s | 44.1s | 8 | 장애 모양은 같음 |
| 공식 D (3회) | 없음 | 23ms (21~28) | 2.8ms | 8.3ms (7.2~8.5) | 22ms (20~28) | 0 | 기준 |
| `171202-D-alloc` | alloc 512k + live | **57ms** | 3.2ms | **13.0ms** | **32.5ms** | 0 | **흔들림**. 짧은 요청의 지연이 1.5~2.5배 (1회) |
| `171952-D-histo` | 히스토그램 6번 | 20ms | 2.8ms | **102.7ms** | **127.6ms** | 0 | **흔들림**. Full GC가 p99에 그대로 나온다 (주변 조회 max 552.7ms) |
| `174108-D-glowroot` | Glowroot | **39ms** | 3.0ms | 9.0ms | **35.7ms** | 0 | 반납·위치 보고(쓰기 요청)가 1.6배 안팎 느려짐, 주변 조회는 범위 근처 (1회) |

- 장애(수십 초 대기)는 관측 도구로 가려지지 않지만, **정상 경로의 ms 단위 지연은 흔들린다**. 메모리 관측을 켠 실행의 지연을 공식 수치로 쓰지 않는다
- alloc 512k가 D에서 지연을 늘린 원인은 확인하지 않았다 (표본 간격을 늘리면 줄어드는지 미검증). Pyroscope 경고문은 0(모든 할당)만 경고하고 512k를 "시작값"으로 권한다 (`Config.java`)

## 8. 캡처

모두 2026-12-06, 부하: 주변 조회 20rps + 위치 보고 20rps + 반납 20건 동시(반납 시각 = 본 부하 +30초), PG 지연 25초. 커밋: 실행 당시 `dbf5011` + 이 문서와 함께 커밋한 실험 도구 변경(앱 코드 변경 없음, `meta.json`에 `-dirty`). 개인정보: 모든 이미지를 열어 확인했다 (클래스 이름·숫자·가짜 대여 ID만 보임).

| 파일 | 실행 | 시간 범위 | 보라는 것 |
|---|---|---|---|
| `../assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-A.png` | `170812-A-alloc` | 08:09:31 ~ 08:10:31 (반납 ~ +60초) | 할당 플레임 그래프의 맨 끝 프레임은 할당한 메서드(`Method.copy`)이지 클래스가 아니다. datasource-proxy 컨텍스트 객체가 상위 |
| `../assets/captures/phase03/20261206-P13-pyroscope-exp02-alloc-D.png` | `171202-D-alloc` | 08:13:07 ~ 08:14:07 | A와 거의 같은 모양 (할당 프로파일로는 고갈이 드러나지 않는다) |
| `../assets/captures/phase03/20261206-P13-pyroscope-exp02-live-A.png` | `170812-A-alloc` | 08:09:31 ~ 08:10:31 | live 1위가 Pyroscope 에이전트 자신의 업로드 버퍼 |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-{before,peak,after}-A.png` | `173621-A-glowroot` | 반납 -25초 / +15초 / +90초 | byte[] 56.3 → 93.2 → 96.4MB, char[] → 7.3MB (+90초는 부하가 계속되는 중이라 연결이 열려 있다) |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-tomcat-{before,peak,after}-A.png` | 같음 | 같음 | 열린 연결(`NioSocketWrapper` 1,960)과 스레드를 기다리는 요청(`SocketProcessor` 758) |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-heap-histogram-queue-{before,peak,after}-A.png` | 같음 | 같음 | Tomcat 작업 큐 칸 794, Hikari 대기 칸 197 (+15초) |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-thread-dump-{before,peak,after}-A.png` | 같음 | 같음 | 장애 중에도 Glowroot UI가 스레드 덤프를 바로 준다. 반납 스레드가 Feign 소켓 읽기에 있다 |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-transaction-return-A.png` | 같음 | 17:37 ~ 17:40 (1분 집계) | 반납 37.6초 = PG 25.0초 + 커넥션 대기 12.6초 |
| `../assets/captures/phase03/20261206-P13-glowroot-exp02-transaction-nearby-A.png` | 같음 | 같음 | 주변 조회 2.09초 중 커넥션 대기 2.08초 |
| `../assets/captures/phase03/20261206-P13-mat-exp02-suspects-A.png` | `172332-A-histo-dump` | 덤프 08:25:09.8 (반납 +18.8초 요청, 1.735초) | 살아 있는 힙 122.9MB, Leak Suspect 1 = 연결 1,996개 |
| `../assets/captures/phase03/20261206-P13-mat-exp02-dominator-A.png` | 같음 | 같음 | Top-Level Dominator Classes: 연결 34.3MB, `Response`·`Request` 200개, `TaskThread` 202개 |
| `../assets/captures/phase03/20261206-P13-mat-exp02-histogram-A.png` | 같음 | 같음 | 클래스 히스토그램(retained): `NioSocketWrapper` → `SocketBufferHandler` → byte[] |

텍스트 근거 (`experiments/exp02-pg-in-tx/results/memory/`): `histogram-{A,D}-*.txt`(히스토그램 시계열·상위 증가), `mat-A-*.txt`(Leak Suspects, 지배 클래스, OQL), `jfr-A-*.txt`(JFR 뷰), `pyroscope-{A,D}-*.txt`(구간별 할당·live), `memory-metrics.md`(Prometheus). 힙 덤프·JFR·MAT 인덱스는 `runs/` 아래(git 제외)에만 있다.

## 9. 다음에 더 빨리 찾으려면

- **"Old가 안 내려온다"를 누수로 읽기 전에** 부하를 뺀 뒤 Full GC 뒤 살아 있는 양(`jcmd GC.class_histogram` 합계 또는 `jvm_gc_live_data_size_bytes`가 혼합 GC 뒤 내려오는지)을 본다. 이번에는 부하 종료 20초 뒤 114MB로 돌아왔다
- **비교 대상(D)을 함께 찍는다**. 덤프 1위(연결 버퍼 26.6%)는 부하 도구가 만든 것이었다. 운영에서는 정상 시간대 덤프가 비교 대상이다
- 대시보드 후보 (가설, 미구현): `tomcat_connections_current`와 Tomcat 작업 큐 길이(지표 없음, `ThreadPoolExecutor.getQueue().size()`를 게이지로 내보내는 방법 미검증)를 힙 그래프 옆에. 큐 길이 지표가 있었으면 EXP-02의 "k6 max 45초 vs 서버 max 30초" 차이(Tomcat 큐 대기, 추정)를 히스토그램 없이 바로 확인했을 것이다. 이번 히스토그램의 큐 칸 984개(+40초)가 그 추정을 뒷받침한다
- 스레드 스택(힙 밖)은 NMT를 켜야 보인다 (M6). 실험 이미지에 `-XX:NativeMemoryTracking=summary` 스위치를 더하는 것은 다음에

## 출처 (2026-12-06 확인)

- async-profiler 옵션 `alloc`, `live`: https://github.com/async-profiler/async-profiler/blob/master/docs/ProfilerOptions.md , 할당 엔진 선택·약한 참조: 소스 `src/profiler.cpp`, `src/objectSampler.cpp`
- Pyroscope 자바 에이전트 v2.9.2: `Config.java`(`PYROSCOPE_PROFILER_ALLOC`, `PYROSCOPE_ALLOC_LIVE`, 0 경고), `AsyncProfilerDelegate.java`(`,alloc=…,live` 명령), `ContinuousProfilingScheduler.java`(업로드마다 stop → dump → start) — https://github.com/grafana/pyroscope-java/tree/v2.9.2
- Pyroscope 프로파일 형식 변환: https://github.com/grafana/jfr-parser (`pprof/parser.go`, `pprof/pprof.go`). 프로파일 종류 표: https://grafana.com/docs/pyroscope/latest/configure-client/profile-types/ (자바는 Alloc Objects·Alloc Space만 "Yes")
- Datadog: https://docs.datadoghq.com/profiler/profile_types/ (Live Heap "The objects and memory allocated by each method that have not yet been garbage collected."), https://docs.datadoghq.com/profiler/profiler_troubleshooting/java/ (기본값·요구 버전·`DD_PROFILING_HEAP_ENABLED`·히스토그램은 Full GC 때 수집), https://docs.datadoghq.com/profiler/guide/solve-memory-leaks/ , 원리는 소스 https://github.com/DataDog/java-profiler (`ddprof-lib/src/main/cpp/objectSampler.cpp`, `livenessTracker.cpp`)
- WhaTap: https://docs.whatap.io/java/instance-performance-analysis (힙 히스토그램 "GC 전까지 유지되는 객체의 개수를 조회하기 때문에 실제로 사용되고 있지 않더라도 해당 목록에는 표시됩니다", 힙 덤프 STW). 수집 방식·실시간 추적 여부는 문서에 없어 미확인
- Glowroot 릴리스: https://github.com/glowroot/glowroot/releases (0.14.5, 0.14.8-beta.3, 0.14.8, 0.14.9-beta.1·2 노트), 힙 히스토그램 구현 `agent/core/.../live/HeapHistogramTool.java`(DiagnosticCommand `gcClassHistogram`, `-all` 없음 → Full GC), 플러그인 기본값은 배포 jar의 `META-INF/glowroot.plugins.json`
- HotSpot `GC.class_histogram`이 Full GC를 요청하는 코드: https://github.com/openjdk/jdk/blob/jdk-25%2B36/src/hotspot/share/services/diagnosticCommand.cpp , jcmd 문서: https://docs.oracle.com/en/java/javase/25/docs/specs/man/jcmd.html
- JFR 뷰 목록: 이미지의 `jfr --help view`(JDK 25.0.5.1), 정의 https://github.com/openjdk/jdk/blob/jdk-25%2B36/src/jdk.jfr/share/classes/jdk/jfr/internal/query/view.ini . `old-object-sample`이라는 뷰는 없고 `memory-leaks-by-class`·`memory-leaks-by-site`가 `OldObjectSample` 이벤트로 만든다
- Eclipse MAT 1.17.0(1.17.0.20260601, 2026-06-10, 최소 Java 21): https://eclipse.dev/mat/download/ , https://eclipse.dev/mat/1.17.0/noteworthy.html . zip SHA-512는 eclipse.org `sums.php` 값과 맞춰 `mat.sh`에 고정
- Elastic APM 자바 에이전트 지원 기술: https://www.elastic.co/docs/reference/apm/agents/java/supported-technologies
- Eclipse Jifa: https://github.com/eclipse-jifa/jifa (릴리스 v0.2.0 2023-10-24, 2026년 커밋 5개), Docker Hub `eclipsejifa/jifa`
