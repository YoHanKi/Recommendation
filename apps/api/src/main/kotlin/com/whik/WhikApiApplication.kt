package com.whik

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

// 루트 패키지(com.whik)에 둬야 presentation·application·domain·infrastructure 하위 패키지가 모두 스캔된다.
@SpringBootApplication
class WhikApiApplication

fun main(args: Array<String>) {
    runApplication<WhikApiApplication>(*args)
}
