package com.whik.experiment

import com.whik.WhikApiApplication
import org.springframework.boot.runApplication

/**
 * 실험 앱 진입점. 서버 애플리케이션(WhikApiApplication)을 그대로 띄우고 `exp` 프로필(application-exp.yml)을 더한다.
 * 실험 전용 빈(com.whik.experiment.*)은 서버의 컴포넌트 스캔(com.whik)에 함께 잡힌다.
 * 이 소스셋은 실험 jar(experimentBootJar)에만 들어가고 서버 jar(bootJar)에는 들어가지 않는다.
 */
fun main(args: Array<String>) {
    runApplication<WhikApiApplication>(*args) { setAdditionalProfiles("exp") }
}
