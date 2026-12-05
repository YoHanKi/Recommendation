package com.whik.application.member

import com.whik.domain.identity.DriverLicenseRepository
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.identity.WithdrawnIdentityRepository
import com.whik.domain.member.MemberRepository
import com.whik.domain.member.MemberWithdrawal
import com.whik.domain.member.TermsAgreementRepository
import com.whik.domain.member.WithdrawalPolicy
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.rental.RentalRepository
import com.whik.domain.rental.RentalStatus
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 탈퇴: 조건 확인(WithdrawalPolicy) → 파기(MemberWithdrawal) → 본인인증·면허 행 삭제.
 * TODO: PG 쪽 빌링키 삭제 API 연동 (카드 삭제와 같은 남은 일)
 */
@Service
class WithdrawalService(
    private val memberRepository: MemberRepository,
    private val rentalRepository: RentalRepository,
    private val identityRepository: IdentityVerificationRepository,
    private val licenseRepository: DriverLicenseRepository,
    private val termsAgreementRepository: TermsAgreementRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val withdrawnIdentityRepository: WithdrawnIdentityRepository,
    private val clock: Clock,
) {
    @Transactional
    fun withdraw(memberId: Long) {
        val member = memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        WithdrawalPolicy.check(member, rentalRepository.existsByMemberIdAndStatusIn(memberId, RentalStatus.UNSETTLED))
        val identity = identityRepository.findByMemberId(memberId)

        MemberWithdrawal.withdraw(
            member, identity, termsAgreementRepository.findActiveByMemberId(memberId),
            paymentMethodRepository.findActiveByMemberId(memberId), clock.instant(),
        )?.let(withdrawnIdentityRepository::save)
        identity?.let(identityRepository::delete)
        licenseRepository.findByMemberId(memberId)?.let(licenseRepository::delete)
    }
}
