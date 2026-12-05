package com.whik.domain.promotion

interface ReferralRepository {
    fun save(referral: Referral): Referral

    fun findByInviteeId(inviteeId: Long): Referral?

    fun countByReferrerId(referrerId: Long): Int

    fun countByReferrerIdAndStatus(
        referrerId: Long,
        status: ReferralStatus,
    ): Int
}
