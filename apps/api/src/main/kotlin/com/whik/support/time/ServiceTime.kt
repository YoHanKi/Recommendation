package com.whik.support.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 서비스 기준 시간대. 저장과 계산은 Instant(UTC)로 하고, 날짜·시각을 사람 기준으로 판단할 때만 이 시간대로 바꾼다
 * (만 나이, 야간 요금, PG 요청 날짜).
 */
object ServiceTime {
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

    fun dateOf(at: Instant): LocalDate = at.atZone(ZONE).toLocalDate()
}
