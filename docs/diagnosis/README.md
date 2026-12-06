# 진단 기록 (DIAG)

지표·도구 캡처로 문제를 탐지하고 원인을 추적한 과정을 남긴다. 템플릿은 [templates/diagnosis.md](../templates/diagnosis.md), 보는 법은 [모니터링·진단 가이드](../04-observability-guide.md)와 [메모리 분석 가이드](../05-memory-analysis-guide.md).

| 번호 | 제목 | 관련 문제 | 상태 |
|---|---|---|---|
| [DIAG-01](DIAG-01-connection-pool-exhaustion-by-pg-call.md) | 반납이 몰린 순간 주변 조회가 45초 걸린다 (PG 호출이 트랜잭션 안에서 커넥션 풀을 고갈) | P13, 결제 | 원인 확인 |
