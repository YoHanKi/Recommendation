package com.whik.application.rental

import com.whik.domain.identity.DriverLicenseRepository
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.member.MemberRepository
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.rental.RentalEligibilityPolicy
import com.whik.domain.rental.RentalRepository
import com.whik.domain.rental.RentalStatus
import org.springframework.stereotype.Component
import java.time.Instant

/**
 * 대여 자격 확인에 필요한 것을 읽어 RentalEligibilityPolicy에 넘긴다. 대여와 예약이 같이 쓴다.
 * 유스케이스 서비스가 아니라 서비스가 쓰는 보조 컴포넌트다 (트랜잭션은 부르는 서비스의 것을 따른다).
 */
@Component
class RentalEligibilityReader(
    private val memberRepository: MemberRepository,
    private val identityRepository: IdentityVerificationRepository,
    private val licenseRepository: DriverLicenseRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val rentalRepository: RentalRepository,
) {
    fun check(
        memberId: Long,
        now: Instant,
    ) = RentalEligibilityPolicy.check(
        member = memberRepository.findById(memberId),
        identity = identityRepository.findByMemberId(memberId),
        license = licenseRepository.findByMemberId(memberId),
        paymentMethod = paymentMethodRepository.findLatestActive(memberId),
        hasUnpaidRental = rentalRepository.existsByMemberIdAndStatusIn(memberId, listOf(RentalStatus.PAYMENT_FAILED)),
        hasActiveRental = rentalRepository.existsByMemberIdAndStatusIn(memberId, RentalStatus.IN_PROGRESS),
        now = now,
    )
}
