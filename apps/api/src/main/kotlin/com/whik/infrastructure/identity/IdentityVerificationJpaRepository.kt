package com.whik.infrastructure.identity

import com.whik.domain.identity.IdentityVerification
import org.springframework.data.jpa.repository.JpaRepository

interface IdentityVerificationJpaRepository : JpaRepository<IdentityVerification, Long> {
    fun findByMemberId(memberId: Long): IdentityVerification?

    fun existsByCiIndex(ciIndex: String): Boolean
}
