package com.whik.domain.pricing

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.OffsetDateTime

class FareCalculatorTest {
    private val policy = FarePolicy(unlockFee = 1000, perMinuteFee = 150, nightSurchargePercent = 20, effectiveFrom = Instant.EPOCH)

    private fun kst(text: String): Instant = OffsetDateTime.parse("${text}+09:00").toInstant()

    @Test
    fun `분 단위로 올려 과금한다`() {
        val fare = FareCalculator.calculate(policy, kst("2026-12-05T12:00:00"), kst("2026-12-05T12:10:30"))

        assertThat(fare.rideFee).isEqualTo(11 * 150)
        assertThat(fare.total).isEqualTo(1000 + 1650)
    }

    @Test
    fun `정확히 10분이면 10분, 바로 반납해도 최소 1분`() {
        assertThat(FareCalculator.billableMinutes(kst("2026-12-05T12:00:00"), kst("2026-12-05T12:10:00"))).isEqualTo(10)
        assertThat(FareCalculator.billableMinutes(kst("2026-12-05T12:00:00"), kst("2026-12-05T12:00:00"))).isEqualTo(1)
    }

    @Test
    fun `야간 할증은 22시 이후에 시작하는 분만 센다`() {
        // 21:55 ~ 22:05: 10분 중 22:00~22:04에 시작하는 5분이 야간
        val fare = FareCalculator.calculate(policy, kst("2026-12-05T21:55:00"), kst("2026-12-05T22:05:00"))

        assertThat(fare.nightSurcharge).isEqualTo(5 * 150 * 20 / 100)
    }

    @Test
    fun `06시 정각부터는 야간이 아니다`() {
        // 05:58 ~ 06:02: 05:58, 05:59 두 분만 야간
        val fare = FareCalculator.calculate(policy, kst("2026-12-06T05:58:00"), kst("2026-12-06T06:02:00"))

        assertThat(fare.nightSurcharge).isEqualTo(2 * 150 * 20 / 100)
    }

    @Test
    fun `할증 합계에서 원 미만은 버린다`() {
        val odd = FarePolicy(unlockFee = 0, perMinuteFee = 155, nightSurchargePercent = 15, effectiveFrom = Instant.EPOCH)

        val fare = FareCalculator.calculate(odd, kst("2026-12-05T23:00:00"), kst("2026-12-05T23:03:00"))

        // 3분 × 155원 × 15% = 69.75원 → 69원
        assertThat(fare.nightSurcharge).isEqualTo(69)
    }

    @Test
    fun `일시정지 구간은 정지 시작 후 15분까지만 절반 요금이다`() {
        // 12:00 시작, 12:05~12:25 정지(20분), 12:30 반납 → 30분 중 15분(12:05~12:19)은 50%
        val pause = PauseWindow(kst("2026-12-05T12:05:00"), kst("2026-12-05T12:25:00"))

        val fare = FareCalculator.calculate(policy, kst("2026-12-05T12:00:00"), kst("2026-12-05T12:30:00"), listOf(pause))

        assertThat(fare.rideFee).isEqualTo(15 * 75 + 15 * 150L)
    }

    @Test
    fun `정지가 야간이면 할증도 절반 요금 기준이다`() {
        // 22:00~22:10 전부 정지: 10분 × 75원 = 750원, 할증 20% = 150원
        val pause = PauseWindow(kst("2026-12-05T22:00:00"), kst("2026-12-05T22:10:00"))

        val fare = FareCalculator.calculate(policy, kst("2026-12-05T22:00:00"), kst("2026-12-05T22:10:00"), listOf(pause))

        assertThat(fare.rideFee).isEqualTo(750)
        assertThat(fare.nightSurcharge).isEqualTo(150)
    }
}
