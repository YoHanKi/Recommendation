// 서버 애플리케이션. 레이어는 패키지로 나눈다: presentation → application → domain ← infrastructure
plugins {
    id("whik.spring-conventions")
    id("org.springframework.boot")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("tools.jackson.module:jackson-module-kotlin")
    runtimeOnly("org.postgresql:postgresql")

    // bootRun 시 루트의 compose.yaml(PostgreSQL)을 자동으로 띄운다
    // developmentOnly는 implementation을 상속하지 않아 BOM을 따로 걸어야 버전이 잡힌다
    developmentOnly(platform(libs.spring.boot.dependencies))
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
}
