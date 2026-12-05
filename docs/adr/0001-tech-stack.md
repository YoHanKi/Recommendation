# ADR-0001: 기술 스택

- 상태: 채택 (2026-12-04 개정, 아래 변경 이력 참고)
- 날짜: 2026-12-04
- 관련 문제: 전체 (P1 ~ P9)

## 배경

Phase 1에서 정할 언어·DB·인프라를 먼저 고정한다. 기준은 두 가지다.

1. **국내 공유 모빌리티 회사가 실제로 쓰는 스택과 맞출 것.** 이 프로젝트에서 내린 판단을 그대로 현업 문맥에서 설명할 수 있어야 한다.
2. **문제 정의서의 핵심 과제를 풀기에 부족함이 없을 것.** 특히 공간 검색(P1·P4·P8), 동시성(P2), 대량 쓰기(P3), 수요 예측·최적화(P7·P9).

### 조사한 회사 (2026-12-04, 채용 공고·기술 사례 기준)

| 회사 | 서비스 | 확인한 스택 | 출처 |
|---|---|---|---|
| 더스윙 | SWING (킥보드·자전거, 15만 대 운영) | Kotlin + Spring 서버, JPA, IoT 디바이스 연동 백엔드, 실시간 위치·상태 처리. Redis·Kafka 등 비동기 처리 경험 우대 | [원티드 399664](https://www.wanted.co.kr/wd/399664), [로켓펀치](https://www.rocketpunch.com/en/jobs/158530) |
| 지바이크 | GCOO (킥보드·자전거) | 기기 상태·현장 작업 데이터 실시간 처리, 대규모 위치·상태 수집, AI 스케줄링·최적화 엔진. Redis·Kafka·RabbitMQ 운영 경험 우대, AWS/GCP | [원티드 382753](https://www.wanted.co.kr/wd/382753) |
| 쏘카 | 쏘카 (카셰어링) | 차량 IoT GPS를 AWS IoT Core → Amazon MSK(Kafka) → ElastiCache for Redis로 처리 (기존에는 RDS로 직접 적재해 성능 문제) | [AWS Big Data Blog](https://aws.amazon.com/blogs/big-data/how-socar-handles-large-iot-data-with-amazon-msk-and-amazon-elasticache-for-redis) |
| 카카오모빌리티 | 카카오 T | Java/Kotlin + Spring, RDBMS(MySQL 등)·NoSQL, Docker·Kubernetes. 일부 조직은 Redis·Kafka 우대 | [원티드 366385](https://www.wanted.co.kr/wd/366385), [인디스워크](https://inthiswork.com/archives/353734) |
| Lime (해외) | 킥보드 | 차량 실시간 데이터를 Kinesis로 수집 (초기엔 RDB 직접 적재). 지오펜스 판정 일부를 기기 쪽으로 이동 | [AWS Startups Blog](https://aws.amazon.com/blogs/startups/how-lime-leverages-data-to-keep-their-e-scooters-charged-and-accessible), [Lime 블로그](https://www.li.me/blog/lime-introduces-new-geofencing-technology-setting-industry-standards-for-scooters) |
| Voi (해외) | 킥보드 | 운영 분석에 H3 육각 격자 | [Voi Engineering](https://medium.com/voi-engineering/how-voi-uses-geospatial-analytics-to-optimize-our-micromobility-fleet-f83b2632060f) |

공고는 웹 검색 결과의 요약으로 확인했고 원문 전체를 읽지는 않았다. 시점마다 바뀌고 마감 여부도 확인하지 않았다. 각 회사가 **어떤 DB를 쓰는지는 공고에서 거의 확인되지 않았다** (카카오모빌리티의 "MySQL 등"이 유일).

공통으로 보이는 패턴:

- 서버는 **Kotlin(또는 Java) + Spring**이 압도적이다. 공유 PM 1위 업체(더스윙)는 Kotlin을 명시한다.
- 실시간 위치·상태는 **메시지 큐(Kafka 계열) + Redis** 조합이 반복해서 나온다. 쏘카와 Lime 모두 "처음엔 RDB에 바로 넣다가 문제가 생겨 바꿨다"는 서사를 갖고 있다. 이 프로젝트 P3가 재현하려는 바로 그 상황이다.
- 수요 예측·최적화는 **Python** 쪽이다.

## 후보

| 영역 | 후보 | 장점 | 단점 |
|---|---|---|---|
| 서버 언어 | **Kotlin** | 공유 PM 업체 공고와 일치. null 안전성, 코루틴. Spring 공식 지원 | Java보다 학습 비용이 있다 |
| | Java | 이미 익숙함. 카카오모빌리티 등에서 여전히 사용 | 목표 회사 중 Kotlin을 명시한 곳이 더 많다 |
| RDB | **PostgreSQL + PostGIS** | geography 타입, GiST 인덱스, `ST_DWithin`, KNN 정렬(`<->`)로 P1·P4·P8을 DB 안에서 정확하게 비교할 수 있다 | 국내 서비스 회사는 MySQL 비중이 더 높다 |
| | MySQL 8 | 국내 현업에서 흔하다. Spatial R-tree 인덱스 지원 | 공간 기능이 PostGIS보다 좁다 (geography 연산·KNN 인덱스 검색이 약함). P1·P4 비교에서 "DB 공간 인덱스" 후보가 약한 쪽으로만 측정된다 |
| 현재 상태 저장 | **Redis** | 쏘카·더스윙·지쿠에서 반복 확인. GEO 명령, 원자적 조건 갱신(Lua) | 휘발성·영속성 설계가 필요 |
| 메시지 큐 | **Kafka (KRaft)** | 쏘카(MSK)·지쿠·더스윙 공고에 등장. 파티션 단위 순서 보장이 기기별 위치 순서 문제(P3)와 맞음 | 로컬에서 무겁다 |
| | RabbitMQ, Redis Streams | 가볍다 | 이력 재처리·파티션 순서 측면에서 P3 요구와 거리가 있다 |
| 인텔리전스 | **Python** (pandas, LightGBM, OR-Tools, h3) | 사실상 표준 | 서버와 언어가 둘로 나뉜다 |

## 결정

| 영역 | 선택 |
|---|---|
| 서버 (서비스 API, 위치 수신) | **Kotlin 2.x + Spring Boot 4.x (JDK 25)**, Gradle Kotlin DSL, Spring Data JPA |
| 기기 시뮬레이터 | **Kotlin** (같은 빌드 공유) |
| DB | **PostgreSQL** (공간 확장 없이 시작) |
| 인텔리전스 | **Python** (uv, pandas, LightGBM, OR-Tools, h3) |
| 로컬 인프라 | Docker Compose |
| 테스트 | JUnit 5, Testcontainers (실제 PostgreSQL로 테스트) |

**처음부터 넣지 않고, 문제가 확인되면 비교할 후보로 남긴 것**

| 후보 | 비교하게 될 상황 (예상) |
|---|---|
| PostGIS (GiST, `ST_DWithin`) | 위도·경도 B-tree 주변 조회가 데이터가 늘며 느려지거나 부정확해질 때 |
| Redis (GEO, 조건 갱신, 분산 락) | 현재 위치 갱신이 DB를 지치게 하거나, 동시 대여에서 DB 락만으로 부족할 때 |
| Kafka 등 메시지 큐 | 위치 보고를 받자마자 저장하는 방식이 폭주를 못 견딜 때 |
| k6, Prometheus + Grafana | 측정이 필요해질 때 (도구 선택이라 ADR 없이 관례를 따른다) |

결정적인 이유:

1. **Kotlin + Spring**: 공유 PM 회사 공고에서 가장 일관되게 나온다. Java/Spring 경험이 그대로 이어지고, 차이는 언어 문법 정도다. Kotlin을 못 쓸 이유(필요한 라이브러리 미지원 등)가 생기면 Java로 내린다.
2. **PostgreSQL**: 공간 문제(주변 조회, 지오펜싱)가 이 프로젝트의 차별점이라, 문제가 확인됐을 때 PostGIS를 같은 DB 안에서 바로 후보로 비교할 수 있는 PostgreSQL로 시작한다. MySQL을 고르면 "DB 공간 인덱스" 후보가 처음부터 약한 상태로 비교된다. 국내 현업에서 흔한 MySQL Spatial은 공간 인덱스를 비교하게 되면 후보로 넣는다.
3. **Redis·Kafka는 미리 넣지 않는다**: 조사한 회사들도 "처음엔 RDB에 바로 넣다가 문제가 생겨 바꿨다"는 순서를 밟았다 (쏘카, Lime). 이 프로젝트도 DB만으로 기능을 만들고, 데이터를 넣어 실제로 병목을 확인한 뒤 후보를 비교해 도입한다.

## 결과와 감수한 점

- **포기한 것**: 국내에서 더 흔한 MySQL을 주 DB로 쓰는 경험. 공간 인덱스 비교에서 일부 보완한다.
- **비용**: Kotlin 학습. 서버(Kotlin)와 인텔리전스(Python)로 언어가 둘이다. 둘 사이는 DB 테이블·배치 결과로만 연결해 결합을 줄인다.
- **확인하지 못한 것**: 조사한 회사들의 실제 DB 종류. 공고에 거의 나오지 않는다.
- **재검토 조건**: Spring Boot 4.x와 Kotlin·필요 라이브러리 사이에 호환 문제가 생기면 Spring Boot 3.x로 내린다.

## 딥다이브

> 2026-12-05 (사용자 결정): Phase 3에서 관련 측정·작업을 할 때 함께 쓴다. 그때까지 이 ADR은 닫지 않는다.

TBD — Phase 1에서 작성한다. DIVE 없이 이 ADR을 닫지 않는다. 지금 채택한 것 기준 후보:

- Spring Data JPA와 Hibernate가 Kotlin 엔티티를 다루는 방식 (프록시, 영속성 컨텍스트, 쓰기 지연)
- PostgreSQL B-tree 인덱스와 다중 컬럼 범위 조건 (위도·경도 주변 조회가 인덱스를 어떻게 타는지)

## 변경 이력

| 날짜 | 변경 | 이유 |
|---|---|---|
| 2026-12-04 | 최초 결정: PostgreSQL + PostGIS, Redis, Kafka(KRaft)까지 채택 | 조사한 회사들의 실시간 위치 처리 조합에 맞춤 |
| 2026-12-04 | PostGIS·Redis·Kafka를 채택에서 빼고 "문제가 확인되면 비교할 후보"로 변경 | 진행 방식을 "작게 시작해 기능을 먼저 만들고, 데이터를 넣어 문제를 만나면 개선"으로 바꿨다. 문제를 겪기 전에 넣으면 도입 전후를 비교할 수 없다 |
