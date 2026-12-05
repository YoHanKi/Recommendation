package com.whik.domain.pricing

import java.time.Instant

/** 일시정지 구간 [startedAt, endedAt). 요금 계산은 대여의 정지 기록을 이 값으로 받는다 */
data class PauseWindow(
    val startedAt: Instant,
    val endedAt: Instant,
) {
    init {
        require(!endedAt.isBefore(startedAt)) { "정지 끝이 시작보다 이르다" }
    }
}
