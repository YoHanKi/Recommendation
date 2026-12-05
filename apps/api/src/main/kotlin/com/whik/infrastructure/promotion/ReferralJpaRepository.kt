package com.whik.infrastructure.promotion

import com.whik.domain.promotion.Referral
import com.whik.domain.promotion.ReferralStatus
import org.springframework.data.jpa.repository.JpaRepository

interface ReferralJpaRepository : JpaRepository<Referral, Long> {
    fun findByInviteeId(inviteeId: Long): Referral?

    fun countByReferrerId(referrerId: Long): Int

    fun countByReferrerIdAndStatus(
        referrerId: Long,
        status: ReferralStatus,
    ): Int
}
