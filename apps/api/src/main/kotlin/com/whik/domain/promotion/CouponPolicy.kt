package com.whik.domain.promotion

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant

/**
 * 쿠폰 정의 (관리자가 만든다). 발급 규칙(기간, 선착순 수량, 회원당 한도)과 할인 규칙을 갖는다.
 *
 * 선착순 수량은 읽고 늘리는 단순 구현이라 동시에 발급하면 초과 발급될 수 있다.
 * Phase 3에서 재현한 뒤 대책을 비교한다 (사용자 결정, 2026-12-05).
 */
@Entity
@Table(name = "coupon_policies")
class CouponPolicy private constructor(
    name: String,
    discountType: DiscountType,
    discountValue: Long,
    maxDiscountAmount: Long?,
    minFareAmount: Long,
    issueType: IssueType,
    code: String?,
    issueStartAt: Instant?,
    issueEndAt: Instant?,
    validDays: Int,
    totalQuantity: Int?,
    perMemberLimit: Int,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false)
    var name: String = name
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var discountType: DiscountType = discountType
        protected set

    @Column(nullable = false, updatable = false)
    var discountValue: Long = discountValue
        protected set

    @Column(updatable = false)
    var maxDiscountAmount: Long? = maxDiscountAmount
        protected set

    /** 할인 전 요금이 이보다 적으면 할인하지 않는다 */
    @Column(nullable = false, updatable = false)
    var minFareAmount: Long = minFareAmount
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var issueType: IssueType = issueType
        protected set

    @Column(unique = true, updatable = false)
    var code: String? = code
        protected set

    var issueStartAt: Instant? = issueStartAt
        protected set

    var issueEndAt: Instant? = issueEndAt
        protected set

    /** 발급 후 사용 기한 (일) */
    @Column(nullable = false)
    var validDays: Int = validDays
        protected set

    /** 선착순 총수량. null이면 무제한 */
    var totalQuantity: Int? = totalQuantity
        protected set

    @Column(nullable = false)
    var issuedCount: Int = 0
        protected set

    @Column(nullable = false)
    var perMemberLimit: Int = perMemberLimit
        protected set

    @Column(nullable = false)
    var active: Boolean = true
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    fun isIssuableAt(at: Instant): Boolean =
        active && (issueStartAt?.let { !at.isBefore(it) } ?: true) && (issueEndAt?.let { at.isBefore(it) } ?: true)

    /**
     * 회원에게 쿠폰 한 장을 발급한다.
     * @param alreadyIssued 이 회원이 이 정책으로 이미 받은 장수. 발급 순번이 되고, (정책, 회원, 순번) unique 제약이 동시 발급을 막는다
     */
    fun issue(
        memberId: Long,
        alreadyIssued: Int,
        at: Instant,
    ): Coupon {
        if (!isIssuableAt(at)) throw WhikException(ErrorCode.COUPON_NOT_ISSUABLE)
        if (alreadyIssued >= perMemberLimit) throw WhikException(ErrorCode.COUPON_ISSUE_LIMIT_EXCEEDED)
        totalQuantity?.let { if (issuedCount >= it) throw WhikException(ErrorCode.COUPON_SOLD_OUT) }
        issuedCount += 1
        return Coupon.issue(id, memberId, alreadyIssued + 1, at, at.plus(Duration.ofDays(validDays.toLong())))
    }

    companion object {
        fun create(
            name: String,
            discountType: DiscountType,
            discountValue: Long,
            maxDiscountAmount: Long?,
            minFareAmount: Long,
            issueType: IssueType,
            code: String?,
            issueStartAt: Instant?,
            issueEndAt: Instant?,
            validDays: Int,
            totalQuantity: Int?,
            perMemberLimit: Int,
            at: Instant,
        ): CouponPolicy {
            fun invalid(reason: String): Nothing = throw WhikException(ErrorCode.INVALID_REQUEST, reason)
            if (name.isBlank()) invalid("쿠폰 이름이 비어 있다")
            when (discountType) {
                DiscountType.FIXED_AMOUNT, DiscountType.FREE_RIDE_MINUTES -> if (discountValue <= 0) invalid("할인 값은 0보다 커야 한다")
                DiscountType.PERCENTAGE -> if (discountValue !in 1..100) invalid("할인율은 1~100%")
                DiscountType.FREE_UNLOCK -> Unit
            }
            if (issueType == IssueType.CODE && code.isNullOrBlank()) invalid("코드형 쿠폰에는 코드가 필요하다")
            if (issueType != IssueType.CODE && code != null) invalid("코드는 코드형 쿠폰에만 쓴다")
            if (issueStartAt != null && issueEndAt != null && !issueStartAt.isBefore(issueEndAt)) invalid("발급 시작이 끝보다 늦다")
            if (validDays <= 0 || perMemberLimit <= 0 || (totalQuantity != null && totalQuantity <= 0) || minFareAmount < 0) invalid("수량·기한 값이 잘못됐다")
            return CouponPolicy(
                name, discountType, if (discountType == DiscountType.FREE_UNLOCK) 0 else discountValue,
                maxDiscountAmount.takeIf { discountType == DiscountType.PERCENTAGE }, minFareAmount, issueType, code?.uppercase(),
                issueStartAt, issueEndAt, validDays, totalQuantity, perMemberLimit, at,
            )
        }
    }
}
