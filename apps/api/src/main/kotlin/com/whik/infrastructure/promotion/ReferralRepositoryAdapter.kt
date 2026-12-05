package com.whik.infrastructure.promotion

import com.whik.domain.promotion.Referral
import com.whik.domain.promotion.ReferralRepository
import com.whik.domain.promotion.ReferralStatus
import org.springframework.stereotype.Repository

@Repository
class ReferralRepositoryAdapter(
    private val jpa: ReferralJpaRepository,
) : ReferralRepository {
    override fun save(referral: Referral): Referral = jpa.save(referral)

    override fun findByInviteeId(inviteeId: Long): Referral? = jpa.findByInviteeId(inviteeId)

    override fun countByReferrerId(referrerId: Long): Int = jpa.countByReferrerId(referrerId)

    override fun countByReferrerIdAndStatus(
        referrerId: Long,
        status: ReferralStatus,
    ): Int = jpa.countByReferrerIdAndStatus(referrerId, status)
}
