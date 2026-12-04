# DIVE-01. Gradle 의존 구성과 Kotlin 컴파일러 플러그인으로 레이어 지키기

- Phase: 1 (관련 문제: 전체)
- 관련 결정·실험: [ADR-0002](../adr/0002-module-structure.md)
- 날짜: 2026-12-04

> **적용 범위 (2026-12-04 개정)**: [ADR-0002](../adr/0002-module-structure.md)가 레이어별 모듈 4개(A안)에서 앱 모듈 하나 + 레이어 패키지(D안)로 바뀌었다.
>
> - 3.3절(Kotlin `final`과 Spring·JPA 프록시), `developmentOnly` BOM 함정은 지금 구조에도 그대로 적용된다.
> - 3.1·3.2절과 8절의 `runtimeOnly`·모듈 간 스캔 검증은 A안에서 확인한 기록이다. 지금은 레이어 규칙을 [코드 가이드](../CODE_GUIDE.md)로 지킨다. 다시 모듈을 나눌 때 참고한다.

## 1. 풀려는 문제

레이어드 구조는 "컨트롤러가 리포지토리를 직접 부르지 않는다" 같은 규칙으로 유지된다. 규칙을 사람의 기억에 맡기면 급한 순간에 깨진다. 그래서 **규칙을 빌드가 지키게** 만든다.

Kotlin + Spring에는 문제가 하나 더 있다. Kotlin 클래스와 메서드는 **기본이 `final`**이다. Spring의 `@Transactional`과 JPA의 지연 로딩은 클래스를 상속한 프록시로 동작한다. 그래서 final이면 프록시를 만들 수 없거나, 더 나쁘게는 **조용히 적용되지 않는다**.

## 2. 해결 기법

| 기법 | 언어·라이브러리 | 한 줄 설명 | 이 프로젝트에서 쓰는가 |
|---|---|---|---|
| Gradle 의존 구성 (`implementation` / `api` / `runtimeOnly` / `compileOnly`) | Gradle | 의존을 컴파일 클래스패스와 실행 클래스패스 중 어디에 넣을지 정한다 | 사용. 레이어 경계를 강제하는 주 수단 |
| `developmentOnly` 구성 | Spring Boot Gradle 플러그인 | 로컬 실행(`bootRun`)에만 쓰고 bootJar에는 넣지 않는 의존 | 사용 (Docker Compose 자동 실행) |
| Kotlin all-open (`kotlin-spring` 프리셋) | Kotlin 컴파일러 플러그인 | 지정한 어노테이션이 붙은 클래스와 멤버를 `open`으로 컴파일 | 사용 |
| Kotlin no-arg (`kotlin-jpa` 프리셋) | Kotlin 컴파일러 플러그인 | `@Entity` 등에 인자 없는 생성자를 합성 | 사용 |
| ArchUnit | 서드파티 | 패키지·클래스 의존 규칙을 테스트로 검사 | 안 씀 (ADR-0002: 처음부터 빡빡하게 하지 않기로 함. 패키지 규칙 위반이 반복되면 도입) |
| Spring Modulith | Spring | 도메인 모듈 경계 검증과 모듈 간 이벤트 | 안 씀 (도메인별 모듈 B안을 고르지 않음) |
| JPMS (`module-info`) | Java | 패키지 export로 캡슐화 | 안 씀 (Spring·Kotlin과의 마찰 대비 이득이 작음) |

## 3. 원리

### 3.1 Gradle 구성과 클래스패스

Gradle은 의존을 **구성(configuration)**이라는 바구니에 담고, 바구니들을 합쳐 두 클래스패스를 만든다.

```
compileClasspath  = compileOnly + implementation + api  (+ 의존 모듈의 api만)
runtimeClasspath  = runtimeOnly + implementation + api  (+ 의존 모듈의 implementation·api·runtimeOnly 전부)
```

- 컴파일러(kotlinc)는 `compileClasspath`만 본다. 거기 없는 클래스를 import하면 `Unresolved reference`가 난다.
- `runtimeOnly(project(":infrastructure"))`는 infrastructure를 **실행 클래스패스에만** 넣는다. 그래서 bootJar 안에 들어가고 Spring이 빈으로 올리지만, apps/api 코드는 import할 수 없다.
- `implementation`은 **전이되지 않는다.** core가 `implementation("jakarta.persistence:jakarta.persistence-api")`로 의존해도, core를 쓰는 apps/api의 컴파일 클래스패스에는 JPA API가 들어가지 않는다. `api(...)`로 바꾸면 새어 나간다.
- Gradle은 프로젝트 간 순환 의존을 그래프 해석 단계에서 오류로 막는다. 그래서 `core → infrastructure` 역방향 의존은 구조적으로 만들 수 없다.

Spring을 써봤다면 익숙한 비유로 보면 이렇다. Maven의 `<scope>runtime</scope>`이 `runtimeOnly`에 해당하고, Gradle의 `api`/`implementation` 구분은 Maven에 없는 "전이 여부" 축이다.

### 3.2 모듈을 넘는 컴포넌트 스캔

`@SpringBootApplication`은 세 가지를 묶은 어노테이션이다.

- `@ComponentScan`: **이 클래스가 있는 패키지와 그 하위**를 스캔한다.
- `@EnableAutoConfiguration`과 `AutoConfigurationPackages`: 같은 패키지를 JPA 엔티티·리포지토리 스캔 기준으로 등록한다.

스캔은 jar 경계를 가리지 않고 실행 클래스패스 전체에서 패키지 이름으로 찾는다. 그래서 진입점을 루트 패키지 `com.whik`에 두면 core(`com.whik.<도메인>...`)와 infrastructure(`com.whik.infrastructure...`)의 빈과 엔티티까지 별도 설정 없이 잡힌다.

### 3.3 Kotlin의 final과 Spring·JPA 프록시

- Spring Boot는 AOP 프록시를 **CGLIB 서브클래스 방식**으로 만든다 (`spring.aop.proxy-target-class=true`가 기본). `@Transactional` 서비스의 프록시는 그 클래스를 상속한 클래스다.
  - 클래스가 final이면 상속할 수 없어 프록시 생성 단계에서 실패한다.
  - 클래스는 open인데 **메서드가 final이면** 프록시가 그 메서드를 오버라이드하지 못한다. 그러면 트랜잭션 없이 원본 메서드가 그대로 실행된다. 예외도 없이.
- Hibernate의 지연 로딩 프록시도 엔티티를 상속한다. final 엔티티는 지연 로딩 대신 즉시 로딩으로 떨어지거나 프록시 생성에 실패한다.
- JPA는 엔티티를 리플렉션으로 만들 때 **인자 없는 생성자**를 쓴다. Kotlin의 주 생성자는 인자를 받으니 따로 만들어줘야 한다.

컴파일러 플러그인은 바이트코드를 만들 때 이걸 해결한다.

- `kotlin-spring` (all-open 프리셋): `@Component`(따라서 `@Service`, `@Repository`, `@Configuration`), `@Transactional`, `@Async`, `@Cacheable`, `@SpringBootTest`가 붙은 클래스와 그 멤버를 open으로 만든다. 메타 어노테이션도 따라간다.
- `kotlin-jpa` (no-arg 프리셋): `@Entity`, `@Embeddable`, `@MappedSuperclass`에 인자 없는 생성자를 합성한다. 이 생성자는 Kotlin 코드에서는 호출할 수 없고 리플렉션으로만 쓰인다.
- **`kotlin-jpa`는 open으로 만들어주지 않는다.** 그래서 `allOpen { annotation("jakarta.persistence.Entity") ... }`를 따로 건다.

## 4. 설정

`build-logic/src/main/kotlin/whik.spring-conventions.gradle.kts`

```kotlin
plugins {
    id("whik.kotlin-conventions")
    id("org.jetbrains.kotlin.plugin.spring")   // @Component·@Transactional 등을 open으로
    id("org.jetbrains.kotlin.plugin.jpa")      // @Entity 등에 no-arg 생성자
}
allOpen {                                       // 엔티티도 open으로 (지연 로딩 프록시)
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}
```

`apps/api/build.gradle.kts`

```kotlin
implementation(project(":core"))
runtimeOnly(project(":infrastructure"))                    // 컴파일 시 안 보이게
developmentOnly(platform(libs.spring.boot.dependencies))   // developmentOnly에는 BOM이 자동으로 안 걸린다
developmentOnly("org.springframework.boot:spring-boot-docker-compose")
```

| 설정 | 값 | 이유 |
|---|---|---|
| `-Xjsr305=strict` | 켬 | Spring API의 `@Nullable`을 Kotlin `T?`로 엄격하게 해석. 끄면 플랫폼 타입(`T!`)이 돼 NPE를 컴파일러가 못 잡는다 |
| `spring.jpa.open-in-view` | `false` | 기본값 `true`는 요청이 끝날 때까지 DB 커넥션을 붙잡는다. 트랜잭션 경계를 core의 응용 서비스로 한정한다 |
| `jvmToolchain(25)` | 25 | ADR-0001. Gradle을 띄운 JDK와 무관하게 컴파일 JDK를 고정 |
| Kotlin 버전 | 2.4.21 | Spring Boot 4.2.0 BOM이 정한 `kotlin.version`과 맞춤. 최신 2.5.0은 Boot가 검증하지 않은 조합이라 보류 |

## 5. 함정과 주의할 점

| 함정 | 증상 | 원인 | 대응 |
|---|---|---|---|
| `developmentOnly`에 BOM 누락 | `Could not find org.springframework.boot:spring-boot-docker-compose:.` (버전이 빈 문자열) | `developmentOnly`는 `implementation`을 상속하지 않아 convention 플러그인이 건 `platform(BOM)`이 적용되지 않음 | `developmentOnly(platform(...))` 추가 (이번 작업에서 실제로 겪음) |
| kotlin-spring 플러그인 누락 | `@Transactional`이 조용히 무시됨 | 메서드가 final이라 CGLIB 프록시가 오버라이드 못 함 | 플러그인 적용, 바이트코드 확인 (8장) |
| `@Entity`에 allOpen 누락 | 지연 로딩이 안 되거나 Hibernate 경고 | kotlin-jpa는 no-arg만 만들고 open은 안 만듦 | `allOpen`에 JPA 어노테이션 추가 |
| 진입점을 하위 패키지에 둠 (`com.whik.api`) | core·infrastructure 빈과 엔티티가 안 잡힘 (`No qualifying bean`, `Not a managed type`) | 컴포넌트 스캔 기준이 진입점 패키지 | 진입점을 `com.whik`에 둔다 |
| core에서 `api(...)`로 의존 | 컨트롤러에서 JPA·Spring 내부 타입이 import됨 | `api`는 소비자의 컴파일 클래스패스로 전이 | core는 `implementation`만 쓴다 |
| 엔티티를 `data class`로 선언 | 지연 로딩 연관을 건드리는 `equals`·`hashCode`·`toString`, 무한 재귀 | data class가 모든 프로퍼티로 자동 생성 | 엔티티는 일반 class, 식별자 기반 equals (미검증) |
| 엔티티 상태를 `val`로 선언 | 변경 감지가 의도대로 안 될 수 있음 | 필드가 final로 컴파일되고 Hibernate가 리플렉션으로 씀 | 바뀌는 상태는 `var` + `protected set` (미검증) |

## 6. 발생할 수 있는 기술 문제

- **빌드 시간**: 모듈이 늘수록 설정 단계가 길어진다. 지금 4개 모듈의 전체 빌드는 1분 남짓이고, 대부분은 첫 의존성 다운로드와 Testcontainers 기동이다 (측정이 아니라 로그 관찰).
- **도메인 간 참조**: core 안에서 rental과 device가 서로 참조하는 건 컴파일러가 막지 않는다. 순환이 생기면 ADR-0002 재검토 조건에 걸린다.
- **Docker 의존 테스트**: 컨텍스트 테스트는 Docker가 없으면 `disabledWithoutDocker`로 **건너뛴다** (실패가 아니다). Docker를 안 띄운 채 "테스트 통과"를 믿으면 안 된다. 리포트에서 `skipped`를 확인한다.
- **bootJar 구성**: infrastructure는 bootJar에 들어가고 `spring-boot-docker-compose`는 빠진다. 운영 이미지에서 Compose를 띄우려 하지 않는다.

## 7. 반드시 할 것 (체크리스트)

- [ ] 새 Spring 모듈에는 `whik.spring-conventions`를 적용한다 (all-open·no-arg 포함)
- [ ] 컨트롤러가 쓰는 모듈은 core뿐. infrastructure는 `runtimeOnly`
- [ ] core는 `implementation`으로만 의존한다 (`api` 금지)
- [ ] 새 엔티티는 일반 class로, 바이트코드가 open이고 no-arg 생성자가 있는지 한 번 확인한다
- [ ] 테스트 리포트에서 Testcontainers 테스트가 `skipped`가 아닌지 확인한다

## 8. 우리 코드에서의 검증

환경: AMD Ryzen 9 8945HS / RAM 32GB / Windows 11 Home, OpenJDK 25.0.4.1 (Corretto), Gradle 9.9.3, Kotlin 2.4.21, Spring Boot 4.2.0, Docker 27.3.1. 기준 커밋 `4528593` 위의 작업 트리.

| 주장 | 확인 방법 | 결과 |
|---|---|---|
| `runtimeOnly`면 apps/api가 infrastructure 클래스를 import할 수 없다 | infrastructure에 `InfraProbe` 클래스를 만들고 apps/api에서 import한 뒤 `./gradlew :apps:api:compileKotlin` | **실패**: `Unresolved reference 'infrastructure'`, `Unresolved reference 'InfraProbe'` |
| kotlin-spring이 `@Service` 클래스와 `@Transactional` 메서드를 open으로 만든다 | core에 `ProbeService` 작성 후 `javap -p` | `public class ProbeService`, `public void run()` (final 없음) |
| allOpen + kotlin-jpa가 엔티티를 open으로 만들고 no-arg 생성자를 합성한다 | core에 `@Entity class ProbeEntity(@Id val id: Long, val name: String)` 작성 후 `javap -p` | `public class ProbeEntity`, `public ProbeEntity(long, String)`과 `public ProbeEntity()` 둘 다 존재 |
| 어노테이션이 없는 클래스는 그대로 final이다 (대조군) | 같은 파일의 `class PlainProbe(val id: Long)` | `public final class PlainProbe` |
| 진입점을 루트 패키지에 두면 모듈을 넘어 컨텍스트가 뜬다 | `WhikApiApplicationTests` (Testcontainers: `postgis/postgis:18-3.7`, `redis:8.12-alpine`) | 통과, skipped 0. HikariCP가 PostgreSQL 커넥션을 맺음 |

실험용 코드는 확인 후 지웠다. 미검증으로 남긴 것: final 메서드에서 `@Transactional`이 조용히 무시되는 실패 사례 자체, 엔티티의 `data class`·`val` 함정. 첫 엔티티를 만드는 Phase에서 테스트로 확인한다.

## 9. 참고 자료

- Gradle, [The Java Library Plugin — API and implementation separation](https://docs.gradle.org/current/userguide/java_library_plugin.html)
- Kotlin, [All-open compiler plugin](https://kotlinlang.org/docs/all-open-plugin.html), [No-arg compiler plugin](https://kotlinlang.org/docs/no-arg-plugin.html)
- Spring Boot, [Kotlin Support](https://docs.spring.io/spring-boot/reference/features/kotlin.html)
- Spring Boot, [Development-time Services (Docker Compose)](https://docs.spring.io/spring-boot/reference/features/dev-services.html)
