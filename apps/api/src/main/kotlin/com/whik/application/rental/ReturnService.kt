package com.whik.application.rental

import com.whik.domain.common.GeoPoint
import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import com.whik.domain.device.DeviceRepository
import com.whik.domain.pricing.Fare
import com.whik.domain.pricing.FareCalculator
import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.FarePolicyRepository
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.CouponRedemption
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalRepository
import com.whik.domain.zone.ReturnZonePolicy
import com.whik.domain.zone.ZoneRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/**
 * 반납: 반납 위치를 확인하고(운영 구역 안, 주차 금지 구역 밖), 요금을 확정하고(대여에 묶인 쿠폰 할인 포함) RentalEnded 이벤트를 발행한다.
 * 반납할 수 없는 위치면 대여는 ACTIVE로 남고 요금은 계속 오른다. 반납은 요청 시각으로 확정하고 잠금 명령은 뒤따른다
 * (기기 통신 장애가 이용자 요금을 늘리지 않게. 잠금 응답이 없으면 기기를 점검 필요로 둔다). 결제는 결제 도메인이 이벤트를 받아 커밋 후에 따로 한다.
 * 반납 서비스가 결제까지 알면 PG 호출이 반납 트랜잭션에 들어오고 이 클래스가 뚱뚱해진다.
 */
@Service
class ReturnService(
    private val rentalRepository: RentalRepository,
    private val deviceRepository: DeviceRepository,
    private val farePolicyRepository: FarePolicyRepository,
    private val zoneRepository: ZoneRepository,
    private val couponRepository: CouponRepository,
    private val couponPolicyRepository: CouponPolicyRepository,
    private val commandRepository: DeviceCommandRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val clock: Clock,
) {
    @Transactional
    fun returnDevice(
        memberId: Long,
        rentalId: Long,
        latitude: Double,
        longitude: Double,
    ): RentalResult.Detail {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        rental.ensureOwnedBy(memberId)
        rental.ensureActive()
        val position = GeoPoint(latitude, longitude)
        ReturnZonePolicy.check(position, zoneRepository.findActiveCandidates(position))
        val device = deviceRepository.findById(rental.deviceId) ?: throw WhikException(ErrorCode.DEVICE_NOT_FOUND)
        val policy = farePolicyRepository.findById(rental.farePolicyId) ?: throw WhikException(ErrorCode.FARE_POLICY_NOT_FOUND)
        val now = clock.instant()

        val fare = FareCalculator.calculate(policy, rental.rideStartedAt(), now)
        val ended = rental.end(memberId, now, position, fare.withDiscount(redeemCoupon(rental, fare, policy, now)))
        device.endRental(position, now)
        commandRepository.save(DeviceCommand.lock(device.id, rental.id, now))
        eventPublisher.publishEvent(ended)
        return RentalResult.Detail.of(rental, payment = null)
    }

    /** 대여에 묶인 쿠폰이 있으면 할인액을 정하고 쿠폰을 쓴다. 할인 계산은 CouponRedemption이 한다 */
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
