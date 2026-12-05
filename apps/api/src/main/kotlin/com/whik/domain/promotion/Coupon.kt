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
import java.time.Instant

/** 회원이 받은 쿠폰 한 장 */
@Entity
@Table(name = "coupons")
class Coupon private constructor(
    policyId: Long,
    memberId: Long,
    issueSeq: Int,
    issuedAt: Instant,
    expiresAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var policyId: Long = policyId
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    /** 이 회원이 이 정책으로 받은 몇 번째 쿠폰인가. (정책, 회원, 순번) unique */
    @Column(nullable = false, updatable = false)
    var issueSeq: Int = issueSeq
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: CouponStatus = CouponStatus.AVAILABLE
        protected set

    @Column(nullable = false, updatable = false)
    var issuedAt: Instant = issuedAt
        protected set

    @Column(nullable = false, updatable = false)
    var expiresAt: Instant = expiresAt
        protected set

    /** 묶인(RESERVED) 또는 사용한(USED) 대여 */
    var rentalId: Long? = null
        protected set

    var usedAt: Instant? = null
        protected set

    fun isUsableAt(at: Instant): Boolean = status == CouponStatus.AVAILABLE && at.isBefore(expiresAt)

    /** 화면에 보일 상태: 만료는 상태가 아니라 시각으로 판단한다 */
    fun displayStatusAt(at: Instant): String = if (status == CouponStatus.AVAILABLE && !at.isBefore(expiresAt)) "EXPIRED" else status.name

    /** 대여 시작 때 이 대여에 묶는다. 남의 쿠폰은 없는 것으로 다룬다 */
    fun reserve(
        memberId: Long,
        rentalId: Long,
        at: Instant,
    ) {
        if (this.memberId != memberId) throw WhikException(ErrorCode.COUPON_NOT_FOUND)
        if (!isUsableAt(at)) throw WhikException(ErrorCode.COUPON_NOT_USABLE)
        status = CouponStatus.RESERVED
        this.rentalId = rentalId
    }

    fun use(at: Instant) {
        check(status == CouponStatus.RESERVED) { "묶인 쿠폰이 아니다: $status" }
        status = CouponStatus.USED
        usedAt = at
    }

    /** 할인이 0원이었거나 대여가 취소돼 쓰지 않았다 */
    fun release() {
        check(status == CouponStatus.RESERVED) { "묶인 쿠폰이 아니다: $status" }
        status = CouponStatus.AVAILABLE
        rentalId = null
    }

    companion object {
        fun issue(
            policyId: Long,
            memberId: Long,
            issueSeq: Int,
            issuedAt: Instant,
            expiresAt: Instant,
        ): Coupon = Coupon(policyId, memberId, issueSeq, issuedAt, expiresAt)
    }
}
