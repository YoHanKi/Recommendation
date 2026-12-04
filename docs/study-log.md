# 설계 리뷰 기록

각 Phase의 설계 리뷰 질문에 대한 답변, 피드백, 리뷰 통과 날짜를 남긴다.

| Phase | 확인 날짜 | 메모 |
|---|---|---|
| 0 | | |
| 1 | | |

---

## Phase 0

### 내 답

1.
2.
3.
4.
5.
6.

### 피드백

### 새로 알게 된 것 / 아직 헷갈리는 것

---

## Phase 1

### 진행 로그

- 2026-12-04 기술 스택 결정 → [ADR-0001](adr/0001-tech-stack.md) (딥다이브 TBD)
- 2026-12-04 모듈 구조 결정 → [ADR-0002](adr/0002-module-structure.md), [DIVE-01](deep-dive/DIVE-01-gradle-modules-and-kotlin-spring.md). 후보 3개 중 "레이어별 모듈, 도메인은 패키지"를 느슨한 규칙으로 채택. 실행 단위는 api + simulator
- 2026-12-04 **트러블슈팅** `./gradlew build`가 `:apps:api:bootJar`에서 실패
  - 증상: `Could not find org.springframework.boot:spring-boot-docker-compose:.` (버전이 빈 문자열)
  - 원인: `developmentOnly` 구성은 `implementation`을 상속하지 않아서, convention 플러그인이 `implementation`에 건 Spring Boot BOM이 적용되지 않음
  - 해결: `developmentOnly(platform(libs.spring.boot.dependencies))` 추가
- 2026-12-04 쿼리 방식(QueryDSL 등)은 지금 정하지 않는다. 동적 쿼리가 처음 필요해지는 시점에 비교 실험으로 정한다. 그때를 위해 합의한 것:
  - 후보: QueryDSL(OpenFeign 포크), MyBatis, Kotlin JDSL, Spring Data JPA 기본(기준선)
  - 비교용 API 후보: 관리자 기기 검색 (선택 필터 + bbox + 정렬·페이징)
  - 비교 항목: 내부 동작·생성 SQL, 성능, 유지보수성, 생태계, 디버깅성, 결과 동등성 + 실행 계획, 메모리 할당·기동 시간, 페이징·정렬 처리
  - Device 설계 방향: Long 시퀀스 PK + 시리얼 unique 컬럼. 좌표는 엔티티에 lat·lng만 두고, 공간 인덱스는 생성 컬럼 대신 `GiST(ST_SetSRID(ST_MakePoint(lng, lat), 4326))` 식 인덱스. 이유: JPQL 계열은 엔티티에 매핑되지 않은 생성 컬럼을 참조할 수 없어서 생성 컬럼을 쓰면 그 후보들만 인덱스를 못 탄다
  - 공고 빈도 조사 결과(전체 통계 없음, 표본): JPA 8/8, MyBatis 5/8, QueryDSL 4/8, Kotlin JDSL은 공고에서 이름을 찾지 못함
- 2026-12-04 Testcontainers(PostGIS 18-3.7, Redis 8.12) 컨텍스트 테스트 통과. Docker가 꺼져 있으면 실패가 아니라 skip되므로 리포트에서 skipped 수를 확인할 것

### 설계 리뷰 질문 ✋

1. apps/api가 infrastructure를 `runtimeOnly`로 의존한다. 이 설정이 막는 것과 막지 못하는 것은 각각 무엇인가?
2. core의 `implementation("jakarta.persistence:jakarta.persistence-api")`를 `api(...)`로 바꾸면 무엇이 달라지는가?
3. kotlin-spring 플러그인을 빼면 `@Transactional` 서비스는 어떻게 되는가? 왜 예외가 나지 않을 수 있는가?
4. 엔티티를 core에 두고 JPA 어노테이션을 허용하면서 포기한 것은 무엇인가? 이게 문제가 되는 시점은 언제인가?
5. 텔레메트리 수집을 별도 앱으로 떼야 한다는 판단은 어떤 측정 결과가 나오면 내릴 수 있는가?

### 내 답

1.
2.
3.
4.
5.

### 피드백

### 새로 알게 된 것 / 아직 헷갈리는 것
