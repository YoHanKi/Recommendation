# DIVE-04. 쿠폰 발급 정합성: 갱신 손실, unique 제약, 쿠폰 상태 전이

- Phase: 2 (관련 문제: 신규. 대여 동시성 P2와 같은 계열)
- 관련 결정·실험: [ADR-0007](../adr/0007-coupon-redemption-and-issuance.md), EXP TBD (선착순 동시 발급)
- 날짜: 2026-12-05

## 1. 풀려는 문제

선착순 100장 쿠폰을 1,000명이 동시에 받으려 하면 100장만 나가야 한다. 한 회원은 한 장만 받아야 하고, 받은 쿠폰은 한 대여에만 쓰여야 한다. 넘치면 회사가 의도하지 않은 할인 비용을 떠안고, 모자라면 이용자 민원이 생긴다.

## 2. 해결 기법

| 기법 | 언어·라이브러리 | 한 줄 설명 | 이 프로젝트에서 쓰는가 |
|---|---|---|---|
| 읽고 늘리기 (read-modify-write) | JPA dirty checking | 엔티티를 읽어 `issuedCount += 1` 후 flush | 사용 (선착순 수량, 대책 없음) |
| unique 제약 | PostgreSQL | 같은 키의 두 번째 INSERT를 DB가 거절 | 사용 (회원당 한도: 정책+회원+순번) |
| 조건부 UPDATE | SQL | `update ... set issued = issued + 1 where id = ? and issued < total`, 영향받은 행 수로 성공 판단 | 비교 후보 |
| 비관적 락 | `SELECT ... FOR UPDATE` | 정책 행을 잠가 발급을 줄 세움 | 비교 후보 |
| 낙관적 락 | JPA `@Version` | 동시에 바꾸면 나중 커밋 실패 → 재시도 필요 | 비교 후보 (선착순에는 실패가 많다) |
| Redis 원자 연산 | Redis `DECR`·Lua | DB 밖에서 수량을 원자적으로 차감 | 비교 후보 (ADR-0001: 문제 확인 후) |

## 3. 원리

### 3.1 갱신 손실 (lost update)

READ COMMITTED(PostgreSQL 기본)에서 두 트랜잭션이 같은 행을 읽으면 둘 다 `issuedCount = 99`를 본다. 각자 `+1` 해서 `100`을 쓰면 마지막 쓰기가 앞의 쓰기를 덮는다. 쿠폰은 두 장 나갔는데 수량은 한 장만 늘어난다. 이걸 **갱신 손실**이라고 한다. 수량 검사(`issuedCount < total`)도 같은 오래된 값으로 하므로, 동시 요청 수만큼 초과 발급될 수 있다.

JPA dirty checking은 `UPDATE coupon_policies SET issued_count = 100 WHERE id = ?`처럼 **계산된 값을 그대로 쓴다**. DB가 "지금 값 + 1"을 계산하지 않으므로 갱신 손실을 막지 못한다. 조건부 UPDATE(`issued_count = issued_count + 1 WHERE issued_count < total`)는 DB가 행 잠금을 잡고 최신 값으로 계산해서 막는다.

### 3.2 발급 순번 + unique 제약 (회원당 한도)

회원당 한도는 행을 새로 넣는 문제라 unique 제약으로 막을 수 있다. 다만 "회원당 N장"은 `(정책, 회원)` unique로는 표현할 수 없다(N=1일 때만 된다). 그래서 **발급 순번**을 둔다.

1. 이 회원이 이 정책으로 받은 장수 k를 센다
2. 순번 k+1로 INSERT
3. `(policy_id, member_id, issue_seq)` unique

같은 회원이 동시에 두 번 요청하면 둘 다 k를 읽어 같은 순번 k+1을 넣으려 한다. 두 번째 INSERT는 unique 위반으로 실패한다. 한도(N)는 도메인이 `alreadyIssued >= perMemberLimit`으로 검사한다. 순번이 N을 넘는 INSERT는 도메인에서 먼저 거절된다.

PostgreSQL에서 unique 검사는 인덱스로 한다. 같은 키를 동시에 넣으면 두 번째 트랜잭션은 첫 번째가 끝날 때까지 기다렸다가, 첫 번째가 커밋되면 위반 오류, 롤백되면 성공한다.

### 3.3 쿠폰 상태 전이

```
AVAILABLE ─reserve(대여 시작)→ RESERVED ─use(반납, 할인>0)→ USED
                                  └─release(할인 0원, 대여 취소)→ AVAILABLE
```

- 대여 시작 때 RESERVED로 바꿔, 같은 쿠폰을 다른 대여에 쓰지 못하게 한다 (순차 요청 기준).
- 만료는 상태로 두지 않는다. `expiresAt`과 현재 시각으로 판단한다. RESERVED로 묶인 뒤 만료 시각이 지나도 반납 때 할인한다 (탈 때 약속한 할인).

## 4. 설정

| 값 | 위치 | 의미 |
|---|---|---|
| `uk_coupons_policy_member_seq` | `V8__promotion.sql` | 회원당 한도의 DB 방어선 |
| `coupons.rental_id unique` | 같음 | 한 대여에 쿠폰 하나 |
| 초대 코드 8자, 32글자 알파벳 | `Member` | 32^8 ≈ 1.1조. 겹치면 unique 위반으로 가입 실패 (재시도 없음) |

## 5. 함정과 주의할 점

| 함정 | 증상 | 원인 | 대응 |
|---|---|---|---|
| JPA로 수량 `+1` | 동시 요청에서 초과 발급 | 계산된 값을 덮어씀 (갱신 손실) | 조건부 UPDATE 등 (Phase 3 비교) |
| unique 위반 후 같은 트랜잭션 계속 사용 | 커밋 시 예외 | Hibernate 세션이 오류 후 쓸 수 없는 상태가 된다 | 위반은 요청 단위 실패(409)로 끝낸다. 한 트랜잭션에서 여러 장을 발급할 때(환영 쿠폰) 주의 |
| `@Transactional` 안에서 `runCatching`으로 발급 실패를 삼킴 | 다른 쿠폰 발급까지 롤백 | DB 오류는 트랜잭션을 rollback-only로 만든다 | 도메인 예외(발급 불가·소진)만 삼키고, DB 오류는 삼키지 않는다 |
| 만료를 상태로 관리 | 배치가 늦으면 만료 쿠폰이 쓰인다 | 상태 갱신 지연 | 시각으로 판단 |

## 6. 발생할 수 있는 기술 문제

- 인기 쿠폰 오픈 시각에 정책 행 하나로 요청이 몰린다. 조건부 UPDATE나 비관적 락은 그 행에서 줄을 서므로 처리량이 행 잠금 시간에 묶인다. Redis는 DB 밖으로 경합을 옮기지만 DB와 수량이 어긋날 수 있다 (보상 처리 필요).
- 회원당 한도 위반이 409 `DUPLICATE_REQUEST`로 나가 "이미 받은 쿠폰" 메시지와 다르다. 동시 요청에서만 생기는 차이라 그대로 둔다.

## 7. 반드시 할 것 (체크리스트)

- [x] 회원당 한도를 DB 제약으로도 막는다
- [x] 한 대여에 쿠폰 하나 (`rental_id unique`)
- [x] 할인은 요금을 넘지 않는다 (`Fare` 생성 시 검사)
- [ ] 선착순 동시 발급 EXP: 같은 정책에 동시 요청 N개 → 발급 수와 `issuedCount` 비교, 후보별 처리량
- [ ] 같은 쿠폰 동시 묶기 재현 (P2와 함께)

## 8. 우리 코드에서의 검증

| 주장 | 검증 | 결과 |
|---|---|---|
| 할인 방식별 계산, 요금 상한, 정률 원 미만 버림 | `CouponRedemptionTest` | 통과 |
| 회원당 한도·선착순 수량 (순차 요청) | `CouponRedemptionTest`, `PromotionApiTest` | 통과 |
| 최소 요금 미달이면 쿠폰을 돌려준다 | `PromotionApiTest` | 통과 |
| 전액 할인이면 PG를 부르지 않는다 | `PromotionApiTest` (승인 요청 0건) | 통과 |
| 동시 발급에서 선착순 수량이 넘친다 | - | **미검증** (Phase 3 EXP) |
| 같은 회원 동시 발급은 unique 제약이 막는다 | - | **미검증** (원리상 그렇다. 동시 요청 테스트 TBD) |

## 9. 참고 자료

- PostgreSQL 문서: Transaction Isolation (Read Committed), Unique Indexes, `SELECT ... FOR UPDATE`
- Martin Kleppmann, *Designing Data-Intensive Applications* 7장 (Lost Updates)
