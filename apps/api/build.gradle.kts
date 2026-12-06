// 서버 애플리케이션. 레이어는 패키지로 나눈다: presentation → application → domain ← infrastructure
plugins {
    id("whik.spring-conventions")
    id("org.springframework.boot")
}

dependencies {
    implementation(platform(libs.spring.cloud.dependencies))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // 스키마는 Flyway 마이그레이션으로 만들고, Hibernate는 검증(validate)만 한다
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    // PG 연동: HTTP 클라이언트(OpenFeign)와 서킷 브레이커(Resilience4j)
    implementation("org.springframework.cloud:spring-cloud-starter-openfeign")
    implementation("io.github.resilience4j:resilience4j-spring-boot4")
    // API 문서 (OpenAPI 3 + Swagger UI). 컨트롤러가 구현하는 XxxApiSpec 인터페이스에 문서 어노테이션을 둔다
    implementation(libs.springdoc.openapi.webmvc.ui)
    // 관측: 지표·트레이스를 Micrometer로 만들고 OTLP로 내보낸다 (로컬에서는 compose의 grafana/otel-lgtm이 받는다)
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    // 로그를 OTLP로 보내려면 Logback → OpenTelemetry 연결이 따로 필요하다 (Boot 스타터에 없음)
    implementation(libs.opentelemetry.logback.appender)
    // PG 호출(OpenFeign)의 http.client.requests 지표·클라이언트 스팬. 없으면 Spring Cloud OpenFeign이 계측을 켜지 않는다
    implementation("io.github.openfeign:feign-micrometer")
    // SQL(JDBC) 스팬: 커넥션 획득~반납(connection), 쿼리(query), 결과 읽기(result-set). Boot 기본 계측에 없다.
    // DataSource를 프록시로 감싼다. 바인드 파라미터 값은 기록하지 않는다 (application.yml jdbc.*)
    implementation(libs.datasource.micrometer.spring.boot)
    runtimeOnly("org.postgresql:postgresql")

    // bootRun 시 루트의 compose.yaml(PostgreSQL)을 자동으로 띄운다
    // developmentOnly는 implementation을 상속하지 않아 BOM을 따로 걸어야 버전이 잡힌다
    developmentOnly(platform(libs.spring.boot.dependencies))
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.awaitility:awaitility-kotlin")
    testImplementation(libs.wiremock.standalone)
}

// bootRun의 작업 디렉터리는 apps/api라서, 루트의 compose.yaml 위치를 알려준다
tasks.bootRun {
    systemProperty("spring.docker.compose.file", rootProject.file("compose.yaml").absolutePath)
}

// 측정 실험(EXP 문서용)은 일반 빌드에서 빼고 따로 돌린다: ./gradlew :apps:api:experiment
tasks.test {
    useJUnitPlatform { excludeTags("experiment") }
}

tasks.register<Test>("experiment") {
    description = "EXP 문서용 측정 실험 (@Tag(\"experiment\"))"
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("experiment") }
    outputs.upToDateWhen { false }
}

// 실험 앱 (EXP-02~): 서버 코드(main) + 실험 전용 코드(src/experiment)를 묶어 컨테이너에서 띄운다.
// test 소스셋을 쓰지 않는 이유: 테스트 설정(config/application.yml의 테스트 키, PG 응답 대기 1초, 관측 내보내기 끔)과
// JUnit·Testcontainers·WireMock이 실행 클래스패스에 같이 실려 실험 조건이 몰래 바뀐다.
// 일반 build에는 들어가지 않는다. 만들기: ./gradlew :apps:api:experimentBootJar
val experimentSourceSet =
    sourceSets.create("experiment") {
        compileClasspath += sourceSets.main.get().output
        runtimeClasspath += sourceSets.main.get().output
    }
configurations[experimentSourceSet.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[experimentSourceSet.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())

tasks.register<org.springframework.boot.gradle.tasks.bundling.BootJar>("experimentBootJar") {
    description = "실험 앱 실행 jar (infra/experiment/Dockerfile이 쓴다)"
    group = "experiment"
    mainClass = "com.whik.experiment.ExperimentApplicationKt"
    classpath(experimentSourceSet.runtimeClasspath)
    targetJavaVersion = JavaVersion.VERSION_25
    destinationDirectory = layout.buildDirectory.dir("experiment")
    archiveFileName = "whik-api-experiment.jar"
}
