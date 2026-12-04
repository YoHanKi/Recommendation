// 표현 계층 + 실행 단위
plugins {
    id("whik.spring-conventions")
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":core"))
    // 실행 시에만 필요. 컨트롤러가 JPA·Redis 구현을 직접 import하면 컴파일 에러가 난다.
    runtimeOnly(project(":infrastructure"))

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // bootRun 시 루트의 compose.yaml(PostgreSQL·Redis)을 자동으로 띄운다
    // developmentOnly는 implementation을 상속하지 않아 BOM을 따로 걸어야 버전이 잡힌다
    developmentOnly(platform(libs.spring.boot.dependencies))
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
}
