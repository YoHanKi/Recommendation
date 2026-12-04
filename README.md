# Mobility Rental Side Project

공유 킥보드/자전거 대여 플랫폼(Part 1)과 수요 예측·재배치 최적화(Part 2)를 직접 설계하고 구현하는 사이드 프로젝트.

목표는 "기능을 많이 만드는 것"이 아니라 **모빌리티 도메인의 핵심 기술 문제를 정의하고, 여러 해결 방식을 비교·측정한 뒤, 근거를 가지고 선택하는 경험**을 쌓는 것이다.

## 진행 원칙

1. **문제 정의가 먼저다.** 무엇을, 왜, 어느 정도 규모로 풀어야 하는지 숫자로 정한 뒤에 기술을 고른다.
2. **해결책은 최소 2개 이상 비교한다.** (예: DB만으로 / Redis로 / 둘을 조합해서) 각각의 장단점을 정리하고, 가능하면 직접 측정해서 비교한다.
3. **이해 확인 후 진행한다.** 각 단계 끝에 이해 확인 질문이 있다. 스스로 답할 수 있고 "이해했다"고 판단될 때만 다음 단계로 넘어간다.
4. **결정은 기록한다.** 기술 선택은 `docs/adr/`에 ADR(Architecture Decision Record)로 남긴다. 나중에 블로그 글과 면접 답변의 재료가 된다.
5. **작게, 깊게.** 기능 하나를 끝까지 파고들어 수치(지연 시간, 처리량, 정합성)로 증명한다.

## 문서

| 문서 | 내용 |
|---|---|
| [docs/00-roadmap.md](docs/00-roadmap.md) | 전체 단계와 각 단계의 산출물·체크포인트 |
| [docs/01-problem-definition.md](docs/01-problem-definition.md) | Part 1 도메인 분석, 규모 추정, 핵심 문제 정의 |
| [docs/02-part2-problem-definition.md](docs/02-part2-problem-definition.md) | Part 2 수요 예측·재배치 문제 정의 |
| [docs/adr/0000-template.md](docs/adr/0000-template.md) | 기술 결정 기록 양식 |
| [docs/study-log.md](docs/study-log.md) | 단계별 이해 확인 기록 |

## 현재 단계

**Phase 0: 도메인 분석과 문제 정의** (진행 중)
