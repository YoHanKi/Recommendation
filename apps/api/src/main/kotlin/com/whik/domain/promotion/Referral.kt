package com.whik.domain.promotion

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 초대 관계. 피초대자는 한 번만 초대받을 수 있다 (invitee unique).
 * 보상은 피초대자가 첫 대여를 반납했을 때 준다. 가입만 하고 타지 않는 가입은 보상하지 않는다 (사용자 결정).
 */
@Entity
@Table(name = "referrals")
class Referral private constructor(
    referrerId: Long,
    inviteeId: Long,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var referrerId: Long = referrerId
        protected set

    @Column(nullable = false, unique = true, updatable = false)
    var inviteeId: Long = inviteeId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ReferralStatus = ReferralStatus.PENDING
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    var rewardedAt: Instant? = null
        protected set

    var rewardCouponId: Long? = null
        protected set

    fun isPending(): Boolean = status == ReferralStatus.PENDING

    fun markRewarded(
        couponId: Long,
        at: Instant,
    ) {
        check(isPending()) { "이미 보상한 초대다" }
        status = ReferralStatus.REWARDED
        rewardCouponId = couponId
        rewardedAt = at
    }

    companion object {
        fun of(
            referrerId: Long,
            inviteeId: Long,
            at: Instant,
        ): Referral {
            require(referrerId != inviteeId) { "자기 자신을 초대할 수 없다" }
            return Referral(referrerId, inviteeId, at)
        }
    }
}
