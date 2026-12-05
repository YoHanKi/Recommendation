package com.whik.domain.pass

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant

/** 회원이 가진 이용권 하나. [startsAt, endsAt) 동안 유효 */
@Entity
@Table(name = "member_passes")
class MemberPass private constructor(
    memberId: Long,
    productId: Long,
    startsAt: Instant,
    endsAt: Instant,
    grantedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Column(nullable = false, updatable = false)
    var productId: Long = productId
        protected set

    @Column(nullable = false, updatable = false)
    var startsAt: Instant = startsAt
        protected set

    @Column(nullable = false, updatable = false)
    var endsAt: Instant = endsAt
        protected set

    @Column(nullable = false, updatable = false)
    var grantedAt: Instant = grantedAt
        protected set

    fun isValidAt(at: Instant): Boolean = !at.isBefore(startsAt) && at.isBefore(endsAt)

    companion object {
        /** 지금부터 상품 기간만큼 (관리자 지급. 구매는 결제 작업 때) */
        fun grant(
            memberId: Long,
            product: PassProduct,
            at: Instant,
        ): MemberPass = MemberPass(memberId, product.id, at, at.plus(Duration.ofDays(product.durationDays.toLong())), at)
    }
}
