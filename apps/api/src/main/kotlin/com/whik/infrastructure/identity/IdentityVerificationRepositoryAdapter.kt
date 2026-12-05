package com.whik.infrastructure.identity

import com.whik.domain.identity.IdentityVerification
import com.whik.domain.identity.IdentityVerificationRepository
import org.springframework.stereotype.Repository

@Repository
class IdentityVerificationRepositoryAdapter(
    private val jpa: IdentityVerificationJpaRepository,
) : IdentityVerificationRepository {
    override fun save(identity: IdentityVerification): IdentityVerification = jpa.save(identity)

    override fun findByMemberId(memberId: Long): IdentityVerification? = jpa.findByMemberId(memberId)

    override fun existsByCiIndex(ciIndex: String): Boolean = jpa.existsByCiIndex(ciIndex)

    override fun delete(identity: IdentityVerification) = jpa.delete(identity)
}
