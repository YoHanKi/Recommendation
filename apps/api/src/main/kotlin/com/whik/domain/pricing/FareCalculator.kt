package com.whik.domain.pricing

import com.whik.support.time.ServiceTime
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * 요금 계산 (상태 없는 도메인 서비스).
 *
 * - 과금 시간: 분 단위 올림, 최소 1분 (10분 30초 → 11분)
 * - 주행 요금: 과금 분 × 분당 요금
 * - 야간 할증: 22:00~06:00(서비스 시간대)에 시작하는 과금 분마다 분당 요금 × 할증률. 합계에서 원 미만은 버린다
 *
 * 대여 시작 시각만 보고 할증을 정하면 21:59에 시작한 긴 대여가 할증을 피한다. 그래서 분마다 센다.
 */
object FareCalculator {
    private val NIGHT_START: LocalTime = LocalTime.of(22, 0)
    private val NIGHT_END: LocalTime = LocalTime.of(6, 0)

    fun calculate(
        policy: FarePolicy,
        startedAt: Instant,
        endedAt: Instant,
    ): Fare {
        require(!endedAt.isBefore(startedAt)) { "반납 시각이 대여 시각보다 이르다" }
        val minutes = billableMinutes(startedAt, endedAt)
        val nightMinutes = (0 until minutes).count { isNight(startedAt.plus(Duration.ofMinutes(it))) }
        return Fare(
            unlockFee = policy.unlockFee,
            rideFee = minutes * policy.perMinuteFee,
            nightSurcharge = nightMinutes * policy.perMinuteFee * policy.nightSurchargePercent / 100,
        )
    }

    fun billableMinutes(
        startedAt: Instant,
        endedAt: Instant,
    ): Long {
        val seconds = Duration.between(startedAt, endedAt).seconds
        return maxOf(1L, (seconds + 59) / 60)
    }

    private fun isNight(at: Instant): Boolean {
        val time = at.atZone(ServiceTime.ZONE).toLocalTime()
        return !time.isBefore(NIGHT_START) || time.isBefore(NIGHT_END)
    }
}
