// 응용 + 도메인 계층. 웹·DB 드라이버를 모른다.
plugins {
    id("whik.spring-conventions")
}

dependencies {
    implementation("org.springframework:spring-context")
    implementation("org.springframework:spring-tx")
    implementation("jakarta.persistence:jakarta.persistence-api")
}
