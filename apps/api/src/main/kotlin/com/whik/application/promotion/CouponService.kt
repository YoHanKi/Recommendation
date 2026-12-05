package com.whik.application.promotion

import com.whik.domain.promotion.CouponPolicy
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.IssueType
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 회원 쿠폰: 코드 입력 발급, 내 쿠폰, 가입 환영 쿠폰 */
@Service
class CouponService(
    private val couponRepository: CouponRepository,
    private val policyRepository: CouponPolicyRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun registerByCode(
        memberId: Long,
        code: String,
    ): PromotionResult.Coupon {
        val policy = policyRepository.findByCode(code) ?: throw WhikException(ErrorCode.COUPON_CODE_NOT_FOUND)
        return PromotionResult.Coupon.of(issue(policy, memberId), policy, clock.instant())
    }

    @Transactional(readOnly = true)
    fun myCoupons(memberId: Long): List<PromotionResult.Coupon> {
        val coupons = couponRepository.findByMemberId(memberId)
        val policies = policyRepository.findByIds(coupons.map { it.policyId }.toSet()).associateBy { it.id }
        val now = clock.instant()
        return coupons.map { PromotionResult.Coupon.of(it, policies.getValue(it.policyId), now) }
    }

    /**
     * 가입 환영 쿠폰. 소진된 정책처럼 도메인이 거절한 발급만 건너뛴다.
     * DB 오류는 삼키지 않는다. 트랜잭션이 rollback-only가 되어 다른 쿠폰까지 롤백되므로 그대로 실패시킨다.
     */
    @Transactional
    fun issueWelcome(memberId: Long) {
        val now = clock.instant()
        policyRepository.findActiveByIssueType(IssueType.WELCOME).filter { it.isIssuableAt(now) }.forEach { policy ->
            try {
                issue(policy, memberId)
            } catch (e: WhikException) {
                log.info("가입 쿠폰 발급 건너뜀 policyId={} reason={}", policy.id, e.errorCode)
            }
        }
    }

    private fun issue(
        policy: CouponPolicy,
        memberId: Long,
    ) = couponRepository.save(policy.issue(memberId, couponRepository.countByPolicyIdAndMemberId(policy.id, memberId), clock.instant()))
}
