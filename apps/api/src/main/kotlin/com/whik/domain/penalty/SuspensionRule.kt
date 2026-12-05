package com.whik.domain.penalty

import java.time.Duration

/**
 * 자동 이용 정지 기준: [window] 안에 위반이 [threshold]회 이상이면 [suspension] 동안 정지.
 * 값은 설정으로 바꾼다 (기본 90일·3회·30일, 이 서비스의 가정값).
 */
data class SuspensionRule(
    val window: Duration,
    val threshold: Int,
    val suspension: Duration,
)
