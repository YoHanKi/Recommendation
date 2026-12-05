package com.whik.domain.pass

import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.ItemDiscount

/**
 * 이용권 혜택을 요금에 적용한다 (이용권·요금 두 도메인).
 * - 잠금 해제 무료: 잠금 해제 요금만큼
 * - 하루 무료 분: 그날 남은 무료 분 × 분당 요금, 단 주행 요금을 넘지 않는다 (야간 할증은 그대로)
 * 사용한 무료 분은 [usage]에 더한다.
 *
 * @param billableMinutes 이 대여의 과금 분
 * @return 항목별 이용권 할인 (쿠폰이 같은 항목을 다시 깎지 않게 넘긴다)
 */
object PassBenefit {
    fun apply(
        product: PassProduct,
        usage: PassUsage,
        fare: Fare,
        farePolicy: FarePolicy,
        billableMinutes: Long,
    ): ItemDiscount {
        val freeMinutes = minOf((product.dailyFreeMinutes - usage.freeMinutesUsed).coerceAtLeast(0).toLong(), billableMinutes)
        usage.use(freeMinutes.toInt())
        return ItemDiscount(
            unlock = if (product.freeUnlock) fare.unlockFee else 0,
            ride = minOf(freeMinutes * farePolicy.perMinuteFee, fare.rideFee),
        )
    }
}
