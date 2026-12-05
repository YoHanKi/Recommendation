package com.whik.domain.pricing

import com.whik.support.time.ServiceTime
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * 요금 계산 (상태 없는 도메인 서비스). 과금은 분 단위로 하고, 분마다 요율을 정한다.
 *
 * - 과금 시간: 분 단위 올림, 최소 1분 (10분 30초 → 11분)
 * - 분당 요율: 그 분이 일시정지 시작 후 [FarePolicy.maxPauseMinutes]분 안이면 [FarePolicy.pauseFeePercent]%, 아니면 100%
 * - 주행 요금: Σ(분당 요금 × 요율)
 * - 야간 할증: 22:00~06:00(서비스 시간대)에 시작하는 분의 (분당 요금 × 요율) × 할증률
 * - 합계에서 원 미만은 버린다 (분마다 버리지 않고 마지막에 한 번)
 *
 * 대여 시작 시각만 보고 할증을 정하면 21:59에 시작한 긴 대여가 할증을 피한다. 그래서 분마다 센다.
 */
object FareCalculator {
    private val NIGHT_START: LocalTime = LocalTime.of(22, 0)
    private val NIGHT_END: LocalTime = LocalTime.of(6, 0)
    private const val FULL_RATE = 100

    fun calculate(
        policy: FarePolicy,
        startedAt: Instant,
        endedAt: Instant,
        pauses: List<PauseWindow> = emptyList(),
    ): Fare {
        require(!endedAt.isBefore(startedAt)) { "반납 시각이 대여 시각보다 이르다" }
        val minuteStarts = (0 until billableMinutes(startedAt, endedAt)).map { startedAt.plus(Duration.ofMinutes(it)) }
        // 금액 × 100 단위로 모아 마지막에 나눈다 (분마다 버리면 오차가 쌓인다)
        val rideCenti = minuteStarts.sumOf { policy.perMinuteFee * rateAt(it, policy, pauses) }
        val nightCenti = minuteStarts.filter(::isNight).sumOf { policy.perMinuteFee * rateAt(it, policy, pauses) }
        return Fare(
            unlockFee = policy.unlockFee,
            rideFee = rideCenti / FULL_RATE,
            nightSurcharge = nightCenti * policy.nightSurchargePercent / (FULL_RATE * 100),
        )
    }

    fun billableMinutes(
        startedAt: Instant,
        endedAt: Instant,
    ): Long {
        val seconds = Duration.between(startedAt, endedAt).seconds
        return maxOf(1L, (seconds + 59) / 60)
    }

    /** 그 분의 요율(%): 정지 구간 안이고 정지 시작 후 최대 정지 시간 안이면 할인 요율 */
    private fun rateAt(
        minuteStart: Instant,
        policy: FarePolicy,
        pauses: List<PauseWindow>,
    ): Long {
        val discounted =
            pauses.any { pause ->
                val discountEnd = minOf(pause.endedAt, pause.startedAt.plus(Duration.ofMinutes(policy.maxPauseMinutes.toLong())))
                !minuteStart.isBefore(pause.startedAt) && minuteStart.isBefore(discountEnd)
            }
        return (if (discounted) policy.pauseFeePercent else FULL_RATE).toLong()
    }

    private fun isNight(at: Instant): Boolean {
        val time = at.atZone(ServiceTime.ZONE).toLocalTime()
        return !time.isBefore(NIGHT_START) || time.isBefore(NIGHT_END)
    }
}
