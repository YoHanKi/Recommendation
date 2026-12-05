package com.whik.domain.identity

interface IdentityVerificationRepository {
    fun save(identity: IdentityVerification): IdentityVerification

    fun findByMemberId(memberId: Long): IdentityVerification?

    fun existsByCiIndex(ciIndex: String): Boolean

    /** 탈퇴 시 파기 */
    fun delete(identity: IdentityVerification)
}
