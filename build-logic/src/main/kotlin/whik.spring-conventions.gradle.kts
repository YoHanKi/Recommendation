// Spring 빈·JPA 엔티티를 쓰는 모듈 공통
plugins {
    id("whik.kotlin-conventions")
    // @Component, @Transactional 등이 붙은 클래스를 open으로 (Kotlin 클래스는 기본 final이라 프록시를 못 만든다)
    id("org.jetbrains.kotlin.plugin.spring")
    // @Entity 등에 인자 없는 생성자 생성 (JPA가 리플렉션으로 인스턴스를 만든다)
    id("org.jetbrains.kotlin.plugin.jpa")
}

// 엔티티도 open으로: final이면 지연 로딩 프록시를 만들 수 없다
allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-reflect")
}
