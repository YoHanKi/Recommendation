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
