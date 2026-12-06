# 메모리 분석 가이드 (JVM)

> 부하 테스트 중 메모리를 **보고, 떠서(dump), 읽는** 방법을 정리한다. [모니터링·진단 가이드](04-observability-guide.md)의 JVM 패널에서 이상을 봤을 때 여기로 온다.
>
> 런타임은 JDK 25 + Spring Boot 4.x다 ([ADR-0001](adr/0001-tech-stack.md)). 측정값은 [DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md)에서 잰 것(3.4절, 5장 "관찰") 말고는 `TBD`이고, 아래 "예상"은 가설이다.

---

## 목차

1. [언제 무엇을 보나](#1-언제-무엇을-보나)
2. [JVM 메모리 구조 요약](#2-jvm-메모리-구조-요약)
3. [수집 방법](#3-수집-방법)
4. [힙 덤프 읽는 법](#4-힙-덤프-읽는-법)
5. [이 서비스에서 재현해 볼 메모리 문제](#5-이-서비스에서-재현해-볼-메모리-문제)
6. [캡처 체크리스트](#6-캡처-체크리스트)
7. [주의할 점](#7-주의할-점)

---

## 1. 언제 무엇을 보나

| 관찰한 증상 | 먼저 볼 것 | 다음 단계 |
|---|---|---|
| 힙 그래프의 **GC 후 바닥**이 시간이 갈수록 오른다 | GC 로그, `jcmd GC.class_histogram` 두 번(간격 두고) 비교 | 힙 덤프 2개를 떠서 비교 |
| 지연 p99가 주기적으로 튄다 | GC 멈춤(`jvm.gc.pause`) 시각과 겹치는지 | 할당 프로파일(JFR) → 할당 많은 코드 |
| CPU는 높은데 처리량이 안 나온다 | GC가 CPU를 쓰는 비율(GC 로그) | 할당 속도 줄이기 |
| `OutOfMemoryError: Java heap space` | 자동 힙 덤프 | 4장 순서로 분석 |
| `OutOfMemoryError: Metaspace` / `Direct buffer memory` / 컨테이너가 OOM으로 죽음(힙은 여유) | Native Memory Tracking | 힙 밖 메모리 |
| 스레드 수가 계속 는다 | 스레드 덤프 (`jcmd Thread.print`) | 스레드 풀 설정 |

**누수(leak)와 과다 사용은 다르다.**
- 누수: 다 쓴 객체가 어딘가에 계속 참조되어 GC가 못 치운다. 부하가 일정해도 GC 후 힙이 계속 오른다.
- 과다 사용: 한 번에 너무 많이 만든다 (대량 조회 결과 전체 로딩 등). 부하가 높을 때만 높고 부하가 빠지면 돌아온다. 하지만 순간적으로 OOM이나 긴 GC 멈춤을 만든다.

---

## 2. JVM 메모리 구조 요약

```
프로세스 메모리 (컨테이너 한도 안에 다 들어가야 함)
├─ 힙 (-Xmx, MaxRAMPercentage)
│   ├─ Young 영역: 새 객체. 대부분 여기서 죽는다 (요청 처리 중 임시 객체)
│   └─ Old 영역: 오래 살아남은 객체 (캐시, 커넥션 풀, 엔티티 매니저에 남은 엔티티…)
├─ Metaspace: 클래스 메타데이터 (Spring·Hibernate 프록시 클래스)
├─ 스레드 스택: 스레드 수 × 스택 크기
├─ Code Cache: JIT 컴파일 결과
└─ Direct / Native: NIO 버퍼, 네이티브 라이브러리
```

- JDK 25의 기본 GC는 서버 환경에서 **G1**이다 (실행 시 `-Xlog:gc`의 첫 줄로 확인). 대안은 짧은 멈춤을 노리는 ZGC다. GC 비교는 문제가 생기면 한다.
- 컨테이너에서 돌리면 JVM은 컨테이너 메모리 한도를 보고 힙 기본값을 정한다. **힙 한도만 보고 컨테이너 한도를 잊으면** 힙은 여유 있는데 컨테이너가 죽는다.
- **shallow size**: 객체 자신의 크기. **retained size**: 그 객체가 사라지면 함께 치워질 수 있는 크기. 누수를 찾을 때는 retained size를 본다.

---

## 3. 수집 방법

`<pid>`는 `jcmd`(인자 없이 실행)로 찾는다.

### 3.1 항상 켜 두기 (부하 테스트 실행 옵션)

```bash
-Xlog:gc*:file=build/gc.log:time,uptime,level,tags   # GC 로그
-XX:+HeapDumpOnOutOfMemoryError                     # OOM 순간 자동 힙 덤프
-XX:HeapDumpPath=build/dumps/
-XX:StartFlightRecording=filename=build/run.jfr,settings=profile,dumpOnExit=true  # JFR 상시 기록
```

> 덤프·JFR 파일은 개인정보(복호화된 이름·휴대폰 등)를 담을 수 있다. **저장소에 커밋하지 않는다** (`build/` 아래에 두고 분석 결과만 문서로 남긴다).

### 3.2 필요할 때

| 목적 | 명령 | 비용 |
|---|---|---|
| 클래스별 객체 수·크기 요약 | `jcmd <pid> GC.class_histogram` | 낮음. Full GC를 유발할 수 있다 |
| 힙 덤프 (살아 있는 객체만) | `jcmd <pid> GC.heap_dump build/dumps/heap-$(date +%H%M%S).hprof` | **높음**. 덤프 동안 애플리케이션이 멈춘다. 힙 크기만큼 디스크 필요 |
| 스레드 덤프 | `jcmd <pid> Thread.print` | 낮음 |
| JFR 즉석 기록 | `jcmd <pid> JFR.start duration=60s filename=build/x.jfr settings=profile` | 낮음 (수 %) |
| 힙 밖 메모리 | 시작 옵션 `-XX:NativeMemoryTracking=summary` 후 `jcmd <pid> VM.native_memory summary` | 낮음 |
| GC 상태 | `jstat -gcutil <pid> 1s` | 낮음 |

**누수 확인은 덤프 하나가 아니라 둘을 비교한다.** 일정 부하에서 시간 간격(예: 10분)을 두고 두 번 떠서, 늘어난 클래스를 찾는다.

### 3.3 도구

| 도구 | 쓰임 |
|---|---|
| Eclipse MAT | 힙 덤프 분석의 표준. Leak Suspects, Dominator Tree, 덤프 비교 |
| JDK Mission Control | JFR 분석: 할당 핫스팟, GC, 락 경합, 스레드 |
| VisualVM | 실시간 힙·스레드 모니터링, 간단한 덤프 열람 |
| IntelliJ Profiler | 개발 중 빠른 확인 (힙 덤프, 할당 플레임 그래프) |
| async-profiler | 할당·CPU 플레임 그래프 (`-e alloc`) |
| Grafana Pyroscope (alloc·live) | 자바 에이전트에 `PYROSCOPE_PROFILER_ALLOC=512k`(+ `PYROSCOPE_ALLOC_LIVE=true`). **할당한 메서드**의 플레임 그래프. 할당된 클래스 이름은 프레임에 없다 ([DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md) 5장) |
| Glowroot | 오픈소스 APM. 내장 UI(4000)의 JVM → Heap histogram(새로고침마다 Full GC), Thread dump, 트랜잭션 타이머(`jdbc get connection` 등). 0.14.8이 Boot 4.2·JDK 25에서 동작. 기본 설정이 바인드 값·쿼리 문자열·외부 호출 URL을 기록한다 (DIAG-02 6장) |

### 3.4 실제로 쓴 명령 (EXP-02 실험 앱, [DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md))

실험 앱은 컨테이너 안 PID 1이다. 결과 파일은 `experiments/exp02-pg-in-tx/runs/`(git 제외)에 둔다.

```bash
# 실행 스크립트 스위치 (기본은 모두 끔 = 공식 조건)
EXP_HISTO=-5,5,20,40,90,140 experiments/exp02-pg-in-tx/run.sh A   # 반납 기준 초마다 jcmd GC.class_histogram
EXP_HEAPDUMP_AT=20 experiments/exp02-pg-in-tx/run.sh A            # jcmd GC.heap_dump → runs/<run>/heap-return+20s.hprof
EXP_JFR=1 experiments/exp02-pg-in-tx/run.sh A                     # JFR.start settings=profile path-to-gc-roots=true
EXP_ALLOC=1 experiments/exp02-pg-in-tx/run.sh A                   # Pyroscope alloc 512k + live
EXP_GLOWROOT=1 experiments/exp02-pg-in-tx/run.sh A                # Glowroot (UI http://localhost:4000)

# 분석
node experiments/exp02-pg-in-tx/histo-diff.mjs <run>               # 히스토그램 시계열에서 많이 늘어난 클래스 표
experiments/exp02-pg-in-tx/mat.sh <run>/heap-return+20s.hprof      # MAT 1.17.0 headless: Leak Suspects, Overview, Top Components
experiments/exp02-pg-in-tx/mat.sh <덤프> '-command=oql "SELECT q.count.value FROM org.apache.tomcat.util.threads.TaskQueue q"' org.eclipse.mat.api:query
docker run --rm -v "$(pwd -W)/<run>:/r" eclipse-temurin:25.0.5.1_2-jdk-noble jfr view allocation-by-class /r/exp02.jfr
node experiments/exp02-pg-in-tx/pyro-alloc.mjs <run> --type alloc|live  # Pyroscope 구간별 할당 요약
node experiments/exp02-pg-in-tx/memory-metrics.mjs <run>...        # Prometheus 힙·승격·GC 멈춤 구간별
```

- `GC.class_histogram`은 기본이 **살아 있는 객체만**(Full GC를 요청)이고 `-all`은 GC 없이 수거 전 객체까지 센다. "무엇이 붙잡혀 쌓이나"를 보려면 기본값을 쓴다. 이 실험 앱(힙 약 115~150MB)에서 한 번에 Full GC 139~164ms가 났고, 정상 경로 p99에 그대로 나온다 (DIAG-02 7장)
- 힙 덤프 250MB에 1.735초 멈춤, MAT 파싱 1분 24초(컨테이너 `-Xmx4g`)
- JDK 25 `jfr view`의 메모리 뷰: `allocation-by-class`, `allocation-by-site`, `allocation-by-thread`, `memory-leaks-by-class`, `memory-leaks-by-site`(OldObjectSample), `object-statistics`(ObjectCount 이벤트, profile 설정에서도 꺼져 있다), `gc`, `gc-pauses`. 전체 목록은 `jfr --help view`
- **"Old가 안 내려온다"를 누수로 읽기 전에** 부하를 뺀 뒤 Full GC 뒤 살아 있는 양을 본다. G1은 혼합 GC 전까지 죽은 Old 객체를 그대로 두므로 `jvm_memory_used_bytes{id="G1 Old Gen"}`만으로는 가를 수 없다

---

## 4. 힙 덤프 읽는 법

Eclipse MAT 기준 순서다.

1. **Overview**: 전체 힙 크기, 상위 retained 객체 파이 차트. 한 덩어리가 대부분을 차지하는지 본다.
2. **Leak Suspects 리포트**: MAT가 자동으로 의심 지점을 찾아준다. 출발점일 뿐 결론이 아니다.
3. **Dominator Tree**: retained size가 큰 순으로 정렬. 맨 위 몇 개가 무엇인지 본다.
   - 예상 후보: `ThreadPoolExecutor`의 작업 대기열(`LinkedBlockingQueue`), Hibernate `PersistenceContext`(`StatefulPersistenceContext`)의 엔티티 맵, 직접 만든 캐시 `Map`.
4. **Path to GC Roots** (weak·soft 참조 제외): 그 객체를 **누가 붙잡고 있는지**. 누수의 원인은 여기서 나온다.
5. **Histogram + 덤프 비교**: 두 덤프에서 객체 수가 늘어난 클래스. 우리 패키지(`com.whik`)로 필터하면 빨리 찾는다.
6. **OQL**: 특정 조건의 객체 세기. 예: `select * from com.whik.domain.device.Device`

**결론을 쓸 때는 세 가지를 같이 쓴다**: 무엇이(클래스, 개수, retained size) / 누가 붙잡고 있나(GC root 경로) / 어떤 코드 경로가 그걸 만들었나(JFR 할당 스택 또는 코드).

---

## 5. 이 서비스에서 재현해 볼 메모리 문제

각 항목은 **가설**이다. 재현되면 DIAG 문서로, 안 되면 "재현 안 됨"으로 기록한다. 둘 다 가치 있는 결과다.

### M1. 반납 후 결제 실행기 대기열이 무한히 쌓인다

- **가설**: 반납 후 결제는 `@Async`로 Spring Boot 기본 실행기(`applicationTaskExecutor`)에서 돈다. 현재 설정 파일에는 풀·대기열 설정이 없다. Spring Boot 기본값은 코어 스레드 8개, **대기열 크기 제한 없음**이다 (가상 스레드를 켜지 않은 경우, 실제 값은 `/actuator/configprops` 또는 실행 중 객체로 확인 필요). PG 응답이 30초씩 걸리면 초당 반납 수 × 30초만큼 작업이 대기열에 쌓인다.
- **재현**: 가짜 PG 응답 지연 30초 + 반납을 초당 수십 건으로 지속.
- **볼 것**: `executor.queued`, 힙의 GC 후 바닥, 덤프의 `LinkedBlockingQueue` retained size와 그 안의 작업 객체 수.
- **연결**: 대기열에 있던 결제는 서버가 죽으면 사라진다 → 누락 스캔(ADR-0005)이 메워야 한다. 메모리 문제와 정합성 문제가 같은 원인에서 나온다.
- **비교 후보 (재현되면)**: 대기열 크기 제한 + 거절 정책 / 가상 스레드 / 결제를 대기열 대신 DB 상태(READY)로만 두고 스캔이 처리.
- **관찰 (2026-12-06, [DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md))**: EXP-02 D(반납 20건, PG 25초)에서 대기열이 쌓이는 것은 보였다 (`executor.queued` 최대 40~46, 히스토그램의 `LinkedBlockingQueue$Node` 5 → 48). 칸 하나가 수십 바이트라 이 규모에서 힙 영향은 측정 오차 안이다. 초당 수십 건 × 30초 조건은 아직 재현하지 않았다.

### M2. 대량 조회가 엔티티를 한꺼번에 들고 온다

- **가설**: 운영 작업 생성 배치(1분), 결제 누락 스캔, 파기 배치처럼 **조건에 맞는 행을 전부 읽는** 코드는 기기 10만 대에서 엔티티 수만 개를 한 번에 만든다. JPA는 엔티티마다 **변경 감지용 스냅샷**도 함께 들고 있어서 메모리가 엔티티 크기의 두 배 가까이 된다 (DIVE-02의 `@Immutable` 관찰과 같은 원리).
- **재현**: 배터리 부족 기기 10만 대를 만들고 작업 생성 배치 실행 시점에 힙 사용량과 GC 멈춤을 본다.
- **볼 것**: 배치 실행 시각의 힙 급등, Old 영역 승격, `StatefulPersistenceContext` retained size, 엔티티 개수.
- **비교 후보**: 페이지 단위 처리(chunk) / 필요한 컬럼만 읽는 프로젝션 / 읽기 전용 힌트 / 처리 후 영속성 컨텍스트 비우기.

### M3. 위치 보고마다 다각형 파싱으로 할당이 폭증한다

- **가설**: 대여 중 기기의 위치 보고마다 bbox 후보 구역을 읽어 엔티티로 만들고, `GeoPolygonConverter`가 JSON을 파싱해 `GeoPoint` 리스트를 만든다. 큰 구역(꼭짓점 수백 개)이 후보면 보고 한 건이 수백 개 객체를 만든다. 누수는 아니지만 **할당 속도**가 높아 GC가 잦아진다.
- **재현**: P4 재현 조건(구역·꼭짓점 수 증가)에서 할당 속도 측정.
- **볼 것**: JFR 할당 핫스팟에서 `GeoPolygonConverter`·`GeoPoint`·Jackson 파서 비율, `jvm.gc.memory.allocated` / s, Young GC 빈도.
- **비교 후보**: 구역 메모리 캐시(변경 시 무효화) / 파싱 결과 재사용 / 격자 사전 계산 (P4 후보와 같음).

### M4. Hibernate 쿼리 계획 캐시가 커진다

- **가설**: `IN (...)` 목록의 원소 개수가 매번 다르면, 개수마다 다른 쿼리로 보고 계획 캐시에 따로 쌓일 수 있다. Hibernate의 `in_clause_parameter_padding` 설정이 이를 줄인다 (설정 여부 확인 필요).
- **재현**: ID 목록 조회를 원소 개수를 바꿔 가며 반복.
- **볼 것**: 덤프에서 `QueryPlanCache`(또는 해당 버전의 계획 캐시 클래스) retained size, 항목 수.

### M5. 캐시를 넣었는데 제한이 없다 (개선 후 회귀 검사)

- **가설**: P1·P4를 개선하며 메모리 캐시를 넣으면, 크기 제한·만료가 없는 `Map`은 기기·구역 수만큼 영원히 자란다.
- **재현**: 캐시 도입 후 장시간(예: 1시간) 일정 부하로 GC 후 바닥 추세 확인.
- **볼 것**: 덤프 2개 비교에서 캐시 맵의 항목 수 증가.

### M6. 스레드가 늘어난다

- **가설**: 시뮬레이터가 기기마다 스레드를 만들거나, 부하가 몰려 Tomcat 요청 스레드가 최대(기본 200)까지 찬다. 스레드는 스택 메모리를 쓴다 (힙 밖).
- **볼 것**: `jvm.threads.live`, 스레드 덤프의 상태별 개수, NMT의 Thread 항목.
- **연결**: 시뮬레이터 동시성 모델(스레드 / 코루틴) 비교는 로드맵 Phase 3의 비교 대상이다.
- **관찰 (2026-12-06, [DIAG-02](diagnosis/DIAG-02-heap-during-pool-exhaustion.md))**: EXP-02 A(커넥션 풀 고갈)에서 요청 스레드가 12 → 202개, `jvm_threads_live` 51 → 242. 힙에서는 처리 중 요청 200개의 처리기·버퍼(약 12.5MB)와 열린 연결마다의 소켓 버퍼(연결당 약 16.5KB)가 늘었고, 부하가 끝나면 반납 전 크기(약 114MB)로 돌아왔다 → **누수가 아니라 스레드·연결 수에 묶인 적체**. 스레드 스택(힙 밖)은 NMT를 켜지 않아 미확인.

---

## 6. 캡처 체크리스트

[캡처 규칙](04-observability-guide.md#8-캡처-규칙)을 따른다. 메모리 문제마다:

- [ ] 힙 사용량 시계열 (GC 후 바닥이 보이게, 부하 조건 표시)
- [ ] GC 멈춤 시계열 또는 GC 로그 요약 (GCViewer, GCEasy 같은 도구 또는 JMC)
- [ ] MAT Dominator Tree 상위 10개
- [ ] 원인 객체의 Path to GC Roots
- [ ] 덤프 2개 비교 히스토그램 (누수 의심 시)
- [ ] JFR 할당 핫스팟 (할당 속도 문제 시)
- [ ] 개선 전후 같은 패널 비교

---

## 7. 주의할 점

- **힙 덤프는 서비스를 멈춘다.** 운영에서는 트래픽을 뺀 인스턴스에서 뜬다. 측정 중이라면 덤프 시점은 측정 구간에서 빼고 기록한다.
- **덤프에는 복호화된 개인정보가 있을 수 있다.** 암호화는 DB 저장 시점의 이야기다. 메모리 안의 엔티티는 평문이다. 덤프 파일은 저장소·공유 드라이브에 올리지 않고, 분석이 끝나면 지운다. 캡처에도 값이 보이지 않게 한다.
- **`GC.class_histogram`과 `-live` 덤프는 Full GC를 유발한다.** 그 시점의 GC 멈춤이 측정값에 섞인다.
- **로컬 Windows + Docker 환경의 한계**: 측정 머신의 메모리 여유, Docker Desktop의 VM 메모리 한도가 결과에 영향을 준다. EXP 환경 블록에 함께 적는다.
