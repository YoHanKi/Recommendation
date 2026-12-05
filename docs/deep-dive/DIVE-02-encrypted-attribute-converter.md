# DIVE-02. JPA AttributeConverter로 개인정보 암호화하기: AES-GCM, 블라인드 인덱스, Hibernate 스냅샷

- Phase: 2 (관련 문제: 개인정보·결제정보 실무 수준 처리)
- 관련 결정·실험: [ADR-0004](../adr/0004-personal-data-encryption.md)
- 날짜: 2026-12-05

## 1. 풀려는 문제

개인정보를 DB에 평문으로 두면 DB 백업, 읽기 권한 계정, SQL 인젝션 한 번으로 전부 샌다. 암호화하면 이번에는 **찾을 수가 없다**(같은 CI로 가입했는지, 이 휴대폰 번호의 회원이 누군지). 그리고 암호화 코드를 서비스마다 쓰면 서비스가 뚱뚱해지고, 한 곳만 빠뜨려도 평문이 저장된다.

## 2. 해결 기법

| 기법 | 언어·라이브러리 | 한 줄 설명 | 이 프로젝트에서 쓰는가 |
|---|---|---|---|
| AES-256-GCM | JDK `javax.crypto` | 인증 태그로 위변조까지 검출하는 대칭 암호 | 사용 |
| AES-CBC + HMAC | JDK | 암호화와 무결성을 따로 조합 | 안 씀 (GCM이 한 번에 한다, 조합 실수 위험) |
| HMAC-SHA256 블라인드 인덱스 | JDK `javax.crypto.Mac` | 키가 있는 해시로 동등 검색용 값 | 사용 |
| JPA `AttributeConverter` (autoApply) | Jakarta Persistence | 필드 타입 단위로 DB 값 ↔ 객체 변환 | 사용 |
| Hibernate `@Immutable` (컨버터) | Hibernate | 변환 대상 타입을 불변으로 알려 스냅샷 복사를 생략 | 사용 |
| `pgcrypto` | PostgreSQL | DB 함수로 암복호화 | 안 씀 (키가 DB로 간다) |

## 3. 원리

### 3.1 AES-GCM

- GCM = CTR 모드 암호화 + GHASH 인증. 출력은 암호문(평문과 같은 길이) + 16바이트 태그.
- **IV(12바이트)는 같은 키로 절대 재사용하면 안 된다.** 재사용하면 두 암호문의 XOR로 평문 XOR가 드러나고, 인증 키까지 복구될 수 있다. 그래서 매번 `SecureRandom`으로 새로 만들고 암호문 앞에 붙여 저장한다. 랜덤 96비트 IV는 같은 키로 약 2^32번 암호화까지 충돌 확률이 무시할 만하다고 알려져 있다 (NIST SP 800-38D. 이 프로젝트에서는 미검증).
- 같은 평문도 매번 다른 암호문이 되므로 **암호문으로 동등 검색이 안 된다**. 그래서 블라인드 인덱스가 필요하다.
- 복잡도: 평문 길이 n에 O(n). 개인정보 필드는 수십 바이트라 비용은 고정 오버헤드(Cipher 초기화)가 대부분이다.

### 3.2 블라인드 인덱스 (HMAC)

- `index = HMAC-SHA256(key, "용도:값")`. 같은 입력은 같은 출력이라 `where ci_index = ?`와 unique 제약을 쓸 수 있다.
- 키 없는 SHA-256을 쓰면 안 되는 이유: 휴대폰 번호는 `010` + 8자리 = 10^8 경우뿐이라, 전부 해시해 보면(사전 공격) 역산된다. HMAC은 키 없이는 계산할 수 없다.
- 용도 접두어(`ci:`, `phone:`)를 붙여, 서로 다른 필드의 인덱스를 비교해 같은 값인지 알아낼 수 없게 한다.
- 암호화 키와 다른 키를 쓴다. 하나가 새도 다른 쪽은 지켜진다.

### 3.3 autoApply 컨버터와 레이어

- `@Converter(autoApply = true)`는 "이 Java 타입의 모든 속성에 이 컨버터를 적용"한다. 엔티티에 `@Convert`를 쓰지 않아도 되므로 **domain이 infrastructure 클래스를 import하지 않는다.**
- 컨버터가 `PersonalDataCipher` 빈을 생성자로 받을 수 있는 이유: Spring Boot가 Hibernate의 `BeanContainer`를 Spring으로 설정해, Hibernate가 컨버터를 만들 때 Spring에게 만들어 달라고 한다.
- Spring Boot의 엔티티 스캔은 `@Converter` 클래스도 함께 찾는다. 루트 패키지(`com.whik`) 아래에 있으면 된다.

### 3.4 Hibernate 스냅샷과 `@Immutable`

- Hibernate는 엔티티를 읽을 때 **스냅샷**(로딩 시점 값의 복사본)을 만들고, flush 때 현재 값과 비교해 바뀐 필드만 UPDATE한다 (dirty checking).
- 처음 보는 타입(우리 값 객체)은 가변이라고 가정한다. 가변 타입을 안전하게 복사하려고, 컨버터가 붙은 속성은 **컨버터로 DB 값으로 바꿨다가 다시 객체로 되돌리는 방식**으로 깊은 복사를 한다. 우리 컨버터에서는 그게 암호화 + 복호화다.
- 컨버터에 `@Immutable`을 붙이면 "이 타입은 불변"이라 복사 없이 참조를 그대로 스냅샷에 둔다.

## 4. 설정

```yaml
whik:
  crypto:
    active-key-version: ${WHIK_CRYPTO_ACTIVE_KEY_VERSION:v1}   # 새로 암호화할 때 쓰는 키
    encryption-keys:
      v1: ${WHIK_CRYPTO_KEY_V1:}          # base64 32바이트 (AES-256)
    blind-index-key: ${WHIK_CRYPTO_BLIND_INDEX_KEY:}            # base64 32바이트 이상
```

- 키가 비어 있으면 `CryptoConfig`가 기동을 멈춘다. 키 없이 떠서 평문을 저장할 수 없게 한다.
- 키 교체: `v2`를 추가하고 `active-key-version`만 `v2`로 바꾼다. `v1` 데이터는 저장 형식의 접두어로 `v1` 키를 골라 계속 읽는다. 테스트 설정은 일부러 `v1`·`v2`를 두고 `v2`를 활성으로 둔다.
- 암호화 컬럼은 `varchar(512)`. 88자 CI → 12+88+16 = 116바이트 → base64 156자 + 접두어.

## 5. 함정과 주의할 점

| 함정 | 증상 | 원인 | 대응 |
|---|---|---|---|
| `@Immutable` 없이 컨버터 사용 | 엔티티를 읽기만 해도 복호화가 2배, flush 때 암호화 발생 | 스냅샷 깊은 복사가 컨버터 왕복으로 일어난다 | 컨버터에 `@Immutable`, 값 객체는 정말 불변으로 |
| 값 객체를 `data class`로 두고 `toString()`을 안 덮음 | 로그·예외에 평문 | data class 기본 `toString()`이 모든 필드 출력 | 마스킹 `toString()` 필수, 테스트로 확인 |
| 암호문 컬럼으로 `where name = ?` | 항상 0건 | 랜덤 IV라 같은 평문도 암호문이 다르다 | 검색 필드는 블라인드 인덱스 컬럼 |
| 블라인드 인덱스를 키 없는 해시로 | 휴대폰 번호 역산 | 경우의 수가 적어 사전 공격 가능 | HMAC + 별도 키 |
| IV 재사용(고정 IV, 카운터 실수) | 평문 XOR 노출, 위조 가능 | GCM 보안 전제 위반 | 매번 `SecureRandom` |
| 암호화 키를 저장소·이미지에 포함 | 키 유출 = 전체 유출 | | 환경변수/KMS, 저장소에 두지 않음 |

## 6. 발생할 수 있는 기술 문제

- **대량 조회 비용**: 회원 목록 1,000명을 읽으면 필드 4개 × 1,000 = 4,000번 복호화. 측정 전(TBD). 관리자 목록 화면처럼 개인정보가 필요 없는 조회는 엔티티 대신 필요한 컬럼만 읽는다.
- **키 분실 = 데이터 분실**: 복구 방법이 없다. 키 백업 절차가 필요하다 (운영 전 과제).
- **블라인드 인덱스 키 교체**: 모든 인덱스를 다시 계산해야 하고, 그동안 검색이 깨진다. 이중 컬럼(옛 키·새 키)으로 옮겨 가는 절차가 필요하다 (미설계).

## 7. 반드시 할 것 (체크리스트)

- [x] 새 개인정보 필드는 분류표에 먼저 추가하고, 값 객체 + 마스킹 `toString()` + 컨버터(`@Immutable`)로 만든다
- [x] 값으로 찾아야 하면 블라인드 인덱스 컬럼을 따로 둔다
- [x] DB에 평문이 남지 않는지 통합 테스트로 확인한다 (`MemberApiTest`, `LicenseApiTest`, `PaymentMethodApiTest`)
- [ ] 키 백업·교체 절차 문서화 (운영 전)
- [ ] 옛 키 데이터 재암호화 배치 (키 교체 시)

## 8. 우리 코드에서의 검증

| 주장 | 검증 | 결과 |
|---|---|---|
| 같은 평문이 매번 다른 암호문이 된다 | `PersonalDataCipherTest` | 통과 |
| 암호문 한 바이트를 바꾸면 복호화가 실패한다 | `PersonalDataCipherTest` (`AEADBadTagException`) | 통과 |
| 옛 키 버전 값을 읽는다 | `PersonalDataCipherTest` | 통과 |
| DB에는 키 버전 접두어가 붙은 암호문만 있다 | `MemberApiTest` 등에서 JDBC로 원본 컬럼 조회 | 통과 |
| `@Immutable`이 스냅샷 왕복을 막는다 | `EncryptedConverterTest`: 암호기에 스파이를 걸고 엔티티 1건(암호화 필드 4개)을 읽은 뒤 flush | 아래 표 |

`EncryptedConverterTest` 측정 (2026-12-05, 커밋 4b918d8 시점 코드, Hibernate는 Spring Boot 4.2.0 BOM 버전):

| | `decrypt` 호출 | `encrypt` 호출 |
|---|---|---|
| `@Immutable` 있음 | 4 | 0 |
| `@Immutable` 없음 | 8 | 미측정 (decrypt 검증에서 먼저 실패) |

`@Immutable`을 빼면 복호화가 필드당 1회에서 2회로 늘었다. 이 차이가 지연에 얼마나 영향을 주는지는 측정하지 않았다 (TBD).

미검증: 랜덤 IV 충돌 한계, 대량 조회 시 복호화 비용.

## 9. 참고 자료

- NIST SP 800-38D, Recommendation for Block Cipher Modes of Operation: GCM and GMAC
- Jakarta Persistence 3.2 명세, `AttributeConverter`와 `Converter.autoApply`
- Hibernate ORM 사용자 가이드, Mutability / `@Immutable`
- 「개인정보의 안전성 확보조치 기준」 제7조 (암호화 의무 대상)
