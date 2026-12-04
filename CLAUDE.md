# 협업 규칙 (Claude용)

이 저장소는 공유 퍼스널 모빌리티 플랫폼 "휙(가칭)"을 개발한다. **기술 선택의 근거를 깊게 이해하면서** 진행하는 것을 원칙으로 한다. 결과물만큼이나 **의사결정 과정의 기록**이 목적이고, 기록은 블로그 글의 재료가 된다.

## 진행 방식

- 사용자가 현재 단계를 "이해했다"고 명시하기 전에는 다음 단계의 구현을 진행하지 않는다.
- 각 단계는 다음 순서를 따른다: 문제 정의 → 후보 해결책 2개 이상과 장단점(DB, Redis, 메시지 큐 등) → 설계 리뷰 질문 → 사용자 확인 → 구현 → 측정 → ADR/회고 기록 → 블로그 초안.
- 정답을 바로 주기보다 판단 근거를 설명한다. 사용자가 리뷰 질문에 답하면 틀린 부분을 짚어준다. 오답(목표에 맞지 않거나 뒤에서 큰 비용을 만드는 선택)은 이유와 함께 분명히 짚는다.
- 현재 단계와 진행 상황은 `docs/00-roadmap.md`와 README 7장, 리뷰 기록은 `docs/study-log.md`에 갱신한다.
- 서비스(비개발) 관점 내용은 `docs/service/`에, 개발 관점 내용은 `docs/` 나머지에 둔다.
- 기술 스택은 [ADR-0001](docs/adr/0001-tech-stack.md)을 따른다: 서버·시뮬레이터는 Kotlin + Spring Boot 4.x(JDK 25), DB는 PostgreSQL + PostGIS, Redis, Kafka(KRaft), 인텔리전스는 Python. 테스트는 JUnit 5 + Testcontainers. ADR에 없는 도구는 현업 관례를 따른다.

## 기록

기록 방법과 디렉토리는 `docs/RECORDING_GUIDE.md`, 템플릿은 `docs/templates/`(ADR 템플릿은 `docs/adr/0000-template.md`).

- **ADR**: 후보가 2개 이상인 결정. 판단 기준은 측정 전에 적고, 사용자에게 후보와 기준을 먼저 보여준다.
- **EXP**: ADR의 근거가 되는 측정. 재현 가능한 스크립트로 만들고 커밋 해시·환경·시드를 남긴다. 비교하지 않은 후보는 그 이유를 쓴다.
- **DIVE (필수)**: 채택한 ADR마다 DIVE를 최소 1개 쓴다. DIVE 없이 ADR을 닫지 않는다. 결정에 쓰이는 기술은 비즈니스 관점에서 끝내지 않는다. 어떤 기법으로 푸는지, 원리(자료구조·알고리즘·복잡도), 실제 설정값과 이유, 함정, 운영 시 생길 기술 문제, 반드시 할 것을 남긴다. 주장은 가능한 한 이 프로젝트의 코드·테스트·측정으로 검증하고, 못 했으면 "미검증"이라고 쓴다.
- **수치를 만들어내지 않는다.** 측정값은 실제 실행 결과만 쓰고, 측정 전이면 `TBD`로 둔다. 규모 수치는 이 서비스의 가정임을 명시한다.
- **진행 로그를 바로 남긴다.** 트러블슈팅(증상 → 원인 → 해결)과 예상과 다른 결과는 발생 즉시 `docs/study-log.md`의 해당 Phase 절에 적는다.
- **사소한 선택은 기록하지 않는다.** 패키지 관리자, 린터·포매터, 버전 같은 도구 선택은 현업 관례를 따르고 ADR/EXP/블로그로 남기지 않는다. 기록 대상은 정합성·성능·아키텍처·예측 품질에 영향을 주는 선택이다.

## 코드 구조 ([ADR-0002](docs/adr/0002-module-structure.md))

- 모듈: `apps/api`(표현), `apps/simulator`, `core`(응용 + 도메인), `infrastructure`(인프라). 도메인은 `core` 안의 `com.whik.<도메인>.application` / `.domain` 패키지로 나눈다.
- 의존 방향은 `apps/api → core ← infrastructure`. apps/api는 infrastructure를 `runtimeOnly`로만 의존하고, core는 `implementation`만 쓴다 (`api` 구성 금지).
- 트랜잭션 경계는 core의 응용 서비스. 도메인 엔티티에 JPA 어노테이션은 허용한다.
- 공통 빌드 설정은 `build-logic`의 convention 플러그인에, 버전은 `gradle/libs.versions.toml`과 Spring Boot BOM에 둔다.
- 커밋 전에 Docker를 켠 상태로 `./gradlew build`를 통과시킨다. Testcontainers 테스트가 skip되지 않았는지 확인한다.

## Phase 완료 조건

구현과 테스트, 측정(EXP), ADR, **ADR별 딥다이브(DIVE)**, 설계 리뷰 기록(study-log), 블로그 초안 2편(`blog/`). 단, 문서만 다루는 Phase 0·1은 블로그를 생략할 수 있다. 딥다이브는 어느 Phase에서도 생략하지 않는다.

## 블로그

- 말투·구조·퇴고 기준은 `docs/BLOG_STYLE.md`, 템플릿은 `docs/templates/blog.md`.
- 짤 후보는 `blog-assets/memes/INDEX.md` (저작권 때문에 git 제외).
- 블로그의 모든 숫자는 EXP·DIVE 문서로 이어져야 한다.

## 문서

- 문서·블로그·커밋 메시지 본문은 한국어로 작성한다. 저장소 문서는 실제 서비스 개발 문서의 톤으로 쓴다.
- 설계 문서의 다이어그램은 mermaid로 쓴다.
