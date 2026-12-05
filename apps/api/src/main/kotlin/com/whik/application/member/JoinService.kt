package com.whik.application.member

import com.whik.domain.identity.IdentityIndexer
import com.whik.domain.identity.IdentityVerification
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.identity.IdentityVerifier
import com.whik.domain.identity.WithdrawnIdentityRepository
import com.whik.domain.member.JoinPolicy
import com.whik.domain.member.Member
import com.whik.domain.member.MemberRepository
import com.whik.domain.member.TermsAgreement
import com.whik.domain.member.TermsAgreementRepository
import com.whik.domain.member.TermsType
import com.whik.domain.member.MemberJoined
import com.whik.domain.promotion.Referral
import com.whik.domain.promotion.ReferralRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.context.ApplicationEventPublisher
import com.whik.support.time.ServiceTime
import com.whik.support.tx.TransactionRunner
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.UUID

@Service
class JoinService(
    private val identityVerifier: IdentityVerifier,
    private val identityIndexer: IdentityIndexer,
    private val memberRepository: MemberRepository,
    private val termsAgreementRepository: TermsAgreementRepository,
    private val identityRepository: IdentityVerificationRepository,
    private val referralRepository: ReferralRepository,
    private val withdrawnIdentityRepository: WithdrawnIdentityRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    /**
     * 본인확인기관 조회는 외부 호출이라 트랜잭션 밖에서 하고, 규칙 확인과 저장만 한 트랜잭션으로 묶는다.
     * 같은 CI로 동시에 가입하면 둘 다 중복 확인을 통과할 수 있지만, ci_index unique 제약이 하나를 막는다.
     * 초대 코드가 있으면 초대 관계를 같은 트랜잭션에 남기고(잘못된 코드면 가입 실패), 커밋 뒤 환영 쿠폰은 이벤트로 발급한다.
     */
    fun join(command: MemberCommand.Join): MemberResult.Detail {
        val agreedTerms = TermsType.parseAll(command.agreedTerms)
        val verified = identityVerifier.verify(command.identityToken)
        val now = clock.instant()
        return tx.write {
            val ciIndex = identityIndexer.indexOf(verified.ci)
            JoinPolicy.check(
                verified.birthDate, agreedTerms, identityRepository.existsByCiIndex(ciIndex), ServiceTime.dateOf(now),
                rejoinRestricted = withdrawnIdentityRepository.isRestricted(ciIndex, now),
            )
            val referrer = command.referralCode?.let { memberRepository.findByReferralCode(it.uppercase()) ?: throw WhikException(ErrorCode.INVALID_REFERRAL_CODE) }

            val member = memberRepository.save(Member.join(UUID.randomUUID().toString(), now))
            termsAgreementRepository.saveAll(agreedTerms.map { TermsAgreement.agree(member.id, it, now) })
            val identity = identityRepository.save(IdentityVerification.of(member.id, verified, identityIndexer, now))
            referrer?.let { referralRepository.save(Referral.of(it.id, member.id, now)) }
            eventPublisher.publishEvent(MemberJoined(member.id))
            MemberResult.Detail.of(member, identity, now)
        }
    }
}
