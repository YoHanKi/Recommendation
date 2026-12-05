package com.whik.application.rental

import com.whik.domain.pass.MemberPassRepository
import com.whik.domain.pass.PassBenefit
import com.whik.domain.pass.PassProductRepository
import com.whik.domain.pass.PassUsage
import com.whik.domain.pass.PassUsageRepository
import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FareCalculator
import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.FarePolicyRepository
import com.whik.domain.pricing.ItemDiscount
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.CouponRedemption
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalPauseRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.time.ServiceTime
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * 반납 때 요금을 확정한다: 정지 구간을 닫고 → 기본 요금(정지 구간 할인 포함) → 이용권 혜택 → 남은 금액에 쿠폰 (사용자 결정 순서).
 * 여러 저장소를 읽어 도메인 계산에 넘기는 준비가 길어서 ReturnService에서 뺀 보조 컴포넌트다 (계산 규칙은 도메인에 있다).
 */
@Component
class FareSettlement(
    private val farePolicyRepository: FarePolicyRepository,
    private val pauseRepository: RentalPauseRepository,
    private val memberPassRepository: MemberPassRepository,
    private val passProductRepository: PassProductRepository,
    private val passUsageRepository: PassUsageRepository,
    private val couponRepository: CouponRepository,
    private val couponPolicyRepository: CouponPolicyRepository,
) {
    fun settle(
        rental: Rental,
        now: Instant,
    ): Fare {
        val farePolicy = farePolicyRepository.findById(rental.farePolicyId) ?: throw WhikException(ErrorCode.FARE_POLICY_NOT_FOUND)
        val startedAt = rental.rideStartedAt()
        val pauses = pauseRepository.findByRentalId(rental.id).onEach { it.end(now) }.map { it.window(now) }
        val base = FareCalculator.calculate(farePolicy, startedAt, now, pauses)

        val passDiscount = applyPass(rental.memberId, base, farePolicy, startedAt, now)
        val afterPass = base.withPassDiscount(passDiscount.total)
        return afterPass.withDiscount(redeemCoupon(rental, afterPass, farePolicy, passDiscount, now))
    }

    /** 과금 시작 시각에 유효했던 이용권으로, 그날(서비스 시간대) 남은 무료 분을 쓴다 */
    private fun applyPass(
        memberId: Long,
        fare: Fare,
        farePolicy: FarePolicy,
        startedAt: Instant,
        now: Instant,
    ): ItemDiscount {
        val pass = memberPassRepository.findValidAt(memberId, startedAt) ?: return ItemDiscount.NONE
        val product = passProductRepository.findById(pass.productId) ?: return ItemDiscount.NONE
        val date = ServiceTime.dateOf(startedAt)
        val usage = passUsageRepository.find(pass.id, date) ?: passUsageRepository.save(PassUsage.of(pass.id, date))
        return PassBenefit.apply(product, usage, fare, farePolicy, FareCalculator.billableMinutes(startedAt, now))
    }

    private fun redeemCoupon(
        rental: Rental,
        fare: Fare,
        farePolicy: FarePolicy,
        passDiscount: ItemDiscount,
        now: Instant,
    ): Long {
        val coupon = couponRepository.findByRentalIdAndStatus(rental.id, CouponStatus.RESERVED) ?: return 0
        val couponPolicy = couponPolicyRepository.findById(coupon.policyId) ?: throw WhikException(ErrorCode.COUPON_NOT_FOUND)
        return CouponRedemption.redeem(coupon, couponPolicy, fare, farePolicy, now, passDiscount)
    }
}
