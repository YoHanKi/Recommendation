package com.whik.application.rental

import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.device.DeviceRepository
import com.whik.domain.identity.DriverLicenseRepository
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.member.MemberRepository
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.pricing.FarePolicyRepository
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalEligibilityPolicy
import com.whik.domain.rental.RentalRepository
import com.whik.domain.rental.RentalStatus
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 대여 시작. 자격 판단은 RentalEligibilityPolicy, 기기 상태 규칙은 Device가 한다. 이 서비스는 읽고 시키고 저장만 한다.
 * 대여는 잠금 해제 대기(UNLOCKING)로 시작하고 잠금 해제 명령을 남긴다. 기기가 응답하면 ACTIVE가 되고 과금이 시작된다.
 *
 * 같은 기기에 두 요청이 동시에 오면 둘 다 AVAILABLE을 읽을 수 있다. MVP는 막지 않고 Phase 3에서 실제로 깨지는지 먼저 확인한다.
 */
@Service
class RentService(
    private val memberRepository: MemberRepository,
    private val identityRepository: IdentityVerificationRepository,
    private val licenseRepository: DriverLicenseRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val rentalRepository: RentalRepository,
    private val deviceRepository: DeviceRepository,
    private val farePolicyRepository: FarePolicyRepository,
    private val couponRepository: CouponRepository,
    private val commandRepository: DeviceCommandRepository,
    private val clock: Clock,
) {
    /** @param couponId 이 대여에 쓸 쿠폰. 대여에 묶여(RESERVED) 반납 때 할인된다 */
    @Transactional
    fun rent(
        memberId: Long,
        deviceId: Long,
        couponId: Long?,
    ): RentalResult.Detail {
        val now = clock.instant()
        RentalEligibilityPolicy.check(
            member = memberRepository.findById(memberId),
            identity = identityRepository.findByMemberId(memberId),
            license = licenseRepository.findByMemberId(memberId),
            paymentMethod = paymentMethodRepository.findLatestActive(memberId),
            hasUnpaidRental = rentalRepository.existsByMemberIdAndStatusIn(memberId, listOf(RentalStatus.PAYMENT_FAILED)),
            hasActiveRental = rentalRepository.existsByMemberIdAndStatusIn(memberId, RentalStatus.IN_PROGRESS),
            now = now,
        )
        val device = deviceRepository.findById(deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        device.startRental()
        val policy = farePolicyRepository.findEffectiveAt(now) ?: throw WhikException(ErrorCode.FARE_POLICY_NOT_FOUND)

        val rental = rentalRepository.save(Rental.start(memberId, deviceId, policy.id, now, device.position))
        commandRepository.save(DeviceCommand.unlock(deviceId, rental.id, now))
        couponId?.let { (couponRepository.findById(it) ?: throw WhikException(ErrorCode.COUPON_NOT_FOUND)).reserve(memberId, rental.id, now) }
        return RentalResult.Detail.of(rental, payment = null)
    }
}
