// 모든 Kotlin 모듈 공통: JDK 25 툴체인, Spring Boot BOM으로 버전 관리, JUnit 5
plugins {
    id("org.jetbrains.kotlin.jvm")
}

val libs = the<VersionCatalogsExtension>().named("libs")

kotlin {
    jvmToolchain(25)
    compilerOptions {
        // JSR-305 널 어노테이션(@javax.annotation.Nullable 등)을 Kotlin 널 타입으로 엄격하게 해석.
        // Spring 7 자체는 JSpecify를 쓰고 Kotlin이 기본으로 엄격하게 읽는다. 이 플래그는 아직 JSR-305를 쓰는 라이브러리용
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

dependencies {
    // testImplementation은 implementation을 상속하므로 테스트에도 BOM이 적용된다
    implementation(platform(libs.findLibrary("spring-boot-dependencies").get()))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
