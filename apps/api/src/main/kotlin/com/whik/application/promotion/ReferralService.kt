package com.whik.application.promotion

import com.whik.domain.member.MemberRepository
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.IssueType
import com.whik.domain.promotion.ReferralRepository
import com.whik.domain.promotion.ReferralStatus
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 친구 초대: 내 초대 현황, 피초대자 첫 대여 반납 때 초대한 사람에게 보상 */
@Service
class ReferralService(
    private val memberRepository: MemberRepository,
    private val referralRepository: ReferralRepository,
    private val couponRepository: CouponRepository,
    private val policyRepository: CouponPolicyRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun myReferral(memberId: Long): PromotionResult.Referral {
        val member = memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        return PromotionResult.Referral(
            referralCode = member.referralCode,
            invitedCount = referralRepository.countByReferrerId(memberId),
            rewardedCount = referralRepository.countByReferrerIdAndStatus(memberId, ReferralStatus.REWARDED),
        )
    }

    /**
     * 피초대자의 대여가 끝났을 때 부른다. 보상하지 않은 초대가 있으면 초대한 사람에게 보상 쿠폰을 준다.
     * 보상 쿠폰 정책이 없으면 보상하지 않고 남겨 두어, 다음 대여 때 다시 시도한다.
     */
    @Transactional
    fun rewardOnRideEnded(inviteeId: Long) {
        val referral = referralRepository.findByInviteeId(inviteeId)?.takeIf { it.isPending() } ?: return
        val now = clock.instant()
        val policy = policyRepository.findActiveByIssueType(IssueType.REFERRAL_REWARD).firstOrNull { it.isIssuableAt(now) }
        if (policy == null) {
            log.warn("초대 보상 쿠폰 정책이 없어 보상을 미룬다 referralId={}", referral.id)
            return
        }
        val coupon = couponRepository.save(policy.issue(referral.referrerId, couponRepository.countByPolicyIdAndMemberId(policy.id, referral.referrerId), now))
        referral.markRewarded(coupon.id, now)
    }
}
