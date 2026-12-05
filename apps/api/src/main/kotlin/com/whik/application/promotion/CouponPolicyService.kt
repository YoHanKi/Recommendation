package com.whik.application.promotion

import com.whik.domain.promotion.CouponPolicy
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.DiscountType
import com.whik.domain.promotion.IssueType
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 쿠폰 정의 (관리자) */
@Service
class CouponPolicyService(
    private val policyRepository: CouponPolicyRepository,
    private val clock: Clock,
) {
    @Transactional
    fun create(command: PromotionCommand.CreatePolicy): PromotionResult.Policy {
        val policy =
            CouponPolicy.create(
                name = command.name,
                discountType = parse<DiscountType>(command.discountType),
                discountValue = command.discountValue,
                maxDiscountAmount = command.maxDiscountAmount,
                minFareAmount = command.minFareAmount,
                issueType = parse<IssueType>(command.issueType),
                code = command.code,
                issueStartAt = command.issueStartAt,
                issueEndAt = command.issueEndAt,
                validDays = command.validDays,
                totalQuantity = command.totalQuantity,
                perMemberLimit = command.perMemberLimit,
                at = clock.instant(),
            )
        return PromotionResult.Policy.from(policyRepository.save(policy))
    }

    private inline fun <reified T : Enum<T>> parse(name: String): T =
        enumValues<T>().find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 값")
}
