package com.whik.infrastructure.identity

import com.whik.domain.identity.IdentityVerification
import com.whik.domain.identity.IdentityVerificationRepository
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface IdentityVerificationJpaRepository : JpaRepository<IdentityVerification, Long> {
    fun findByMemberId(memberId: Long): IdentityVerification?

    fun existsByCiIndex(ciIndex: String): Boolean
}

@Repository
class IdentityVerificationRepositoryAdapter(
    private val jpa: IdentityVerificationJpaRepository,
) : IdentityVerificationRepository {
    override fun save(identity: IdentityVerification): IdentityVerification = jpa.save(identity)

    override fun findByMemberId(memberId: Long): IdentityVerification? = jpa.findByMemberId(memberId)

    override fun existsByCiIndex(ciIndex: String): Boolean = jpa.existsByCiIndex(ciIndex)
}
