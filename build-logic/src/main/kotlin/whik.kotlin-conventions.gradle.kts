// 모든 Kotlin 모듈 공통: JDK 25 툴체인, Spring Boot BOM으로 버전 관리, JUnit 5
plugins {
    id("org.jetbrains.kotlin.jvm")
}

val libs = the<VersionCatalogsExtension>().named("libs")

kotlin {
    jvmToolchain(25)
    compilerOptions {
        // Spring의 @Nullable 등 JSR-305 어노테이션을 Kotlin 널 타입으로 엄격하게 해석
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

dependencies {
    implementation(platform(libs.findLibrary("spring-boot-dependencies").get()))
    testImplementation(platform(libs.findLibrary("spring-boot-dependencies").get()))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
