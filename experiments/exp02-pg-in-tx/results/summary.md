# EXP-02 조건별 요약

`analyze.mjs`가 `runs.csv`에서 만든다 (커밋 a381b73으로 돈 실행만). 칸은 **중앙값 (최소~최대)**, n은 실행 수. 지연은 k6가 잰 값(요청 전체, 본 부하 150초)이고, "서버 max"는 서버 지표(`http.server.requests` max)다.

### 이용자가 겪는 것 (k6)

| 조건 | n | 반납 p50 | 반납 max | 반납 실패 | 주변 조회 p50 | 주변 조회 p99 | 주변 조회 max | 주변 조회 1초 초과 | 주변 조회 실패 | 위치 보고 p99 | 위치 보고 max | 위치 보고 1초 초과 | 위치 보고 실패 | dropped |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| A | 3 | 25.0s (25.0s~25.1s) | 50.6s (50.6s~50.6s) | 0 | 3.5ms (3.2ms~3.5ms) | 43.8s (43.8s~44.3s) | 45.5s (45.3s~45.7s) | 1059 (1058~1075) | 5 (4~6) | 44.0s (44.0s~44.1s) | 45.9s (45.4s~46.1s) | 1060 (1058~1077) | 3 | 0 |
| B | 3 | 25.1s (25.1s~25.2s) | 25.2s (25.2s~25.3s) | 0 | 2.9ms (2.6ms~3.3ms) | 9.6ms (8.5ms~12ms) | 80ms (72ms~90ms) | 0 | 0 | 29ms (28ms~33ms) | 135ms (119ms~161ms) | 0 | 0 | 0 |
| C | 3 | 33ms (23ms~33ms) | 92ms (37ms~119ms) | 0 | 2.8ms (2.8ms~3.1ms) | 7.9ms (7.8ms~11ms) | 77ms (62ms~123ms) | 0 | 0 | 21ms (20ms~21ms) | 114ms (99ms~127ms) | 0 | 0 | 0 |
| C-NS | 3 | 30.1s (30.0s~30.1s) | 30.2s (30.0s~55.1s) | 10 | 3.1ms (2.7ms~3.3ms) | 28.8s (28.7s~28.8s) | 30.1s (30.1s~30.1s) | 637 (632~638) | 5 (4~5) | 28.7s (28.7s~28.8s) | 30.1s (30.0s~30.2s) | 637 (634~640) | 3 (1~5) | 0 |
| D | 3 | 23ms (21ms~28ms) | 77ms (47ms~111ms) | 0 | 2.8ms (2.8ms~3.0ms) | 8.3ms (7.2ms~8.5ms) | 54ms (49ms~69ms) | 0 | 0 | 22ms (20ms~28ms) | 127ms (115ms~168ms) | 0 | 0 | 0 |
| B-OSIV | 3 | 25.1s (25.1s~25.1s) | 50.2s (50.2s~50.2s) | 0 | 3.6ms (3.6ms~4.0ms) | 44.3s (44.2s~44.3s) | 45.7s (45.5s~45.8s) | 1063 (1057~1064) | 90 | 44.3s (44.3s~44.4s) | 45.9s (45.5s~46.1s) | 1062 (1060~1066) | 90 | 0 |
| A (서킷 끔) | 1 | 25.0s | 50.5s | 0 | 3.7ms | 43.8s | 46.2s | 1056 | 2 | 43.9s | 45.9s | 1058 | 4 | 0 |
| A (PG 35초) | 1 | 30.2s | 30.2s | 10 | 3.4ms | 29.0s | 30.2s | 650 | 11 | 29.1s | 30.2s | 651 | 10 | 0 |

### 원인 지표 (서버·DB)

| 조건 | n | Hikari active max | pending max | 획득 시간 초과 | 획득 max | 사용 max | Tomcat busy max | Tomcat 연결 max | 주변 조회 서버 max | 반납 서버 max | idle in tx max | idle in tx 초 | 최장 트랜잭션 | @Async 대기열 max |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| A | 3 | 10 | 199 (198~199) | 8 (7~9) | 30.0s (30.0s~30.0s) | 25.2s (25.1s~25.2s) | 200 | 2021 | 30.0s (30.0s~30.1s) | 50.6s (50.6s~50.6s) | 10 | 56 (56~58) | 24.9s (24.8s~25.0s) | 12 (6~13) |
| B | 3 | 2 (1~10) | 0 (0~12) | 0 | 83ms (75ms~146ms) | 128ms (116ms~138ms) | 22 (21~23) | 2021 | 80ms (67ms~88ms) | 25.2s (25.2s~25.3s) | 2 (1~8) | 3 (3~7) | 0.0s (0.0s~0.1s) | 0 |
| C | 3 | 1 (0~1) | 0 | 0 | 73ms (20ms~102ms) | 111ms (97ms~125ms) | 2 (0~3) | 2021 | 76ms (19ms~121ms) | 88ms (33ms~117ms) | 3 (2~7) | 4 (4~10) | 0.0s (0.0s~0.0s) | 0 |
| C-NS | 3 | 10 | 209 | 35 (33~38) | 30.1s (30.0s~30.1s) | 30.1s (30.0s~55.1s) | 200 | 2021 | 30.1s (30.0s~30.1s) | 30.1s (30.0s~55.1s) | 5 (4~7) | 6 (6~9) | 0.1s (0.1s~0.1s) | 12 |
| D | 3 | 2 (1~2) | 0 | 0 | 28ms (25ms~95ms) | 125ms (113ms~167ms) | 2 (0~2) | 2021 | 19ms (19ms~25ms) | 76ms (44ms~109ms) | 1 (1~2) | 5 (2~8) | 0.0s (0.0s~0.0s) | 42 (40~46) |
| B-OSIV | 3 | 10 | 199 | 189 | 30.2s (30.1s~30.2s) | 25.1s (25.1s~25.1s) | 200 | 2021 | 30.2s (30.2s~30.2s) | 50.2s (50.2s~50.2s) | 6 (5~7) | 8 (6~9) | 0.1s (0.1s~0.1s) | 32 |
| A (서킷 끔) | 1 | 10 | 199 | 6 | 30.0s | 25.1s | 200 | 2021 | 30.0s | 50.5s | 10 | 58 | 24.8s | 2 |
| A (PG 35초) | 1 | 10 | 195 | 31 | 30.1s | 30.1s | 200 | 2021 | 30.1s | 30.2s | 10 | 37 | 29.8s | 0 |

### 요청 스레드(http-nio-8080-exec-*) 분류 (스레드 덤프, 반납 후 +5초 / +20초 / +35초. 스레드 수는 Tomcat이 필요할 때 늘려 최대 200)

| 조건 | n | +5s 커넥션 대기 | +5s 그중 보류 커넥션 쥠 | +5s PG 응답 대기 | +5s DB 실행 | +5s 유휴 | +20s 커넥션 대기 | +20s 그중 보류 커넥션 쥠 | +20s PG 응답 대기 | +20s DB 실행 | +20s 유휴 | +35s 커넥션 대기 | +35s 그중 보류 커넥션 쥠 | +35s PG 응답 대기 | +35s DB 실행 | +35s 유휴 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| A | 3 | 178 (176~178) | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 |
| B | 3 | 0 | 0 | 20 | 1 (0~2) | 3 (1~3) | 0 | 0 | 20 | 0 | 4 (4~5) | 0 | 0 | 0 | 0 (0~1) | 24 (23~25) |
| C | 3 | 0 | 0 | 0 | 0 | 22 (20~22) | 0 | 0 | 0 | 0 | 22 (20~22) | 0 | 0 | 0 | 0 (0~1) | 22 (19~22) |
| C-NS | 3 | 187 (184~190) | 10 | 0 | 0 | 0 | 200 | 10 | 0 | 0 | 0 | 0 | 0 | 0 (0~1) | 0 | 199 (199~200) |
| D | 3 | 0 | 0 | 0 | 0 | 21 (21~22) | 0 | 0 | 0 | 0 (0~1) | 21 (20~22) | 0 | 0 | 0 | 0 | 21 (21~22) |
| B-OSIV | 3 | 180 (178~182) | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 |
| A (서킷 끔) | 1 | 164 | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 |
| A (PG 35초) | 1 | 176 | 0 | 10 | 0 | 0 | 190 | 0 | 10 | 0 | 0 | 0 | 0 | 0 | 0 | 200 |

### 결제·서킷 (실행마다)

| 실행 | 조건 | 결제 상태 | 대여 상태 | PG 요청 기록 | 서킷 끝 상태 | 서킷 열린 시각(반납 후 초) | 거부 호출 |
|---|---|---|---|---|---|---|---|
| 20261206-153738-A | A | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-155915-A | A | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-162055-A | A | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-154117-B | B | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 27 | 0 |
| 20261206-160245-B | B | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 27 | 0 |
| 20261206-162426-B | B | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 27 | 0 |
| 20261206-154446-C | C | APPROVED=2 IN_PROGRESS=1 | ENDED=20 PAID=2 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=2 | closed | - | 0 |
| 20261206-160618-C | C | APPROVED=2 IN_PROGRESS=1 | ENDED=20 PAID=2 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=2 | closed | - | 0 |
| 20261206-162756-C | C | APPROVED=2 IN_PROGRESS=1 | ENDED=20 PAID=2 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=2 | closed | - | 0 |
| 20261206-154816-C-NS | C-NS | APPROVED=5 IN_PROGRESS=1 | ACTIVE=10 ENDED=7 PAID=5 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=5 | closed | - | 0 |
| 20261206-160951-C-NS | C-NS | APPROVED=4 IN_PROGRESS=1 | ACTIVE=10 ENDED=8 PAID=4 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=4 | closed | - | 0 |
| 20261206-163127-C-NS | C-NS | APPROVED=4 IN_PROGRESS=1 | ACTIVE=10 ENDED=8 PAID=4 | APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=4 | closed | - | 0 |
| 20261206-155156-D | D | APPROVED=21 IN_PROGRESS=1 | ENDED=1 PAID=21 | APPROVAL/NOT_SENT=2 APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=21 | half_open | 52 | 2 |
| 20261206-161336-D | D | APPROVED=20 IN_PROGRESS=1 READY=1 | ENDED=2 PAID=20 | APPROVAL/NOT_SENT=4 APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=20 | half_open | 51 | 4 |
| 20261206-163506-D | D | APPROVED=20 IN_PROGRESS=1 READY=1 | ENDED=2 PAID=20 | APPROVAL/NOT_SENT=4 APPROVAL/REQUESTED=1 APPROVAL/SUCCEEDED=20 | half_open | 51 | 4 |
| 20261206-155535-B-OSIV | B-OSIV | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-161715-B-OSIV | B-OSIV | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-163849-B-OSIV | B-OSIV | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | half_open | 52 | 0 |
| 20261206-164601-A | A (서킷 끔) | APPROVED=22 | PAID=22 | APPROVAL/SUCCEEDED=22 | closed | - | 0 |
| 20261206-164229-A | A (PG 35초) | APPROVED=2 FAILED=10 | ACTIVE=10 PAID=2 PAYMENT_FAILED=10 | APPROVAL/DECLINED=10 APPROVAL/SUCCEEDED=2 | half_open | 32 | 10 |
