package com.whik.application.penalty

import com.whik.domain.penalty.SuspensionRule
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** 자동 이용 정지 기준 (기본: 90일 안 3회 → 30일 정지, 이 서비스의 가정값) */
@ConfigurationProperties("whik.penalty")
class PenaltyProperties(
    val window: Duration = Duration.ofDays(90),
    val threshold: Int = 3,
    val suspension: Duration = Duration.ofDays(30),
) {
    fun rule(): SuspensionRule = SuspensionRule(window, threshold, suspension)
}
