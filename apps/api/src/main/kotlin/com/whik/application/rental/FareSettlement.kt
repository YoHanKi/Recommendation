package com.whik.application.rental

import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FareCalculator
import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.FarePolicyRepository
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.CouponRedemption
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalPauseRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * 반납 때 요금을 확정한다: 정지 구간을 닫고 → 기본 요금(정지 구간 할인 포함) → 쿠폰 할인.
 * 여러 저장소를 읽어 도메인 계산에 넘기는 준비가 길어서 ReturnService에서 뺀 보조 컴포넌트다 (계산 규칙은 도메인에 있다).
 */
@Component
class FareSettlement(
    private val farePolicyRepository: FarePolicyRepository,
    private val pauseRepository: RentalPauseRepository,
    private val couponRepository: CouponRepository,
    private val couponPolicyRepository: CouponPolicyRepository,
) {
    fun settle(
        rental: Rental,
        now: Instant,
    ): Fare {
        val farePolicy = farePolicyRepository.findById(rental.farePolicyId) ?: throw WhikException(ErrorCode.FARE_POLICY_NOT_FOUND)
        val pauses = pauseRepository.findByRentalId(rental.id).onEach { it.end(now) }.map { it.window(now) }
        val fare = FareCalculator.calculate(farePolicy, rental.rideStartedAt(), now, pauses)
        return fare.withDiscount(redeemCoupon(rental, fare, farePolicy, now))
    }

    private fun redeemCoupon(
        rental: Rental,
        fare: Fare,
        farePolicy: FarePolicy,
        now: Instant,
    ): Long {
        val coupon = couponRepository.findByRentalIdAndStatus(rental.id, CouponStatus.RESERVED) ?: return 0
        val couponPolicy = couponPolicyRepository.findById(coupon.policyId) ?: throw WhikException(ErrorCode.COUPON_NOT_FOUND)
        return CouponRedemption.redeem(coupon, couponPolicy, fare, farePolicy, now)
    }
}
