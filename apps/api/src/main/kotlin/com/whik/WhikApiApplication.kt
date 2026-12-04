package com.whik

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

// 루트 패키지(com.whik)에 둬야 core·infrastructure 모듈의 빈과 엔티티까지 스캔된다.
@SpringBootApplication
class WhikApiApplication

fun main(args: Array<String>) {
    runApplication<WhikApiApplication>(*args)
}
