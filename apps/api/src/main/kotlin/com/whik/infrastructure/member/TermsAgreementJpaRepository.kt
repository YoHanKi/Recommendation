package com.whik.infrastructure.member

import com.whik.domain.member.TermsAgreement
import org.springframework.data.jpa.repository.JpaRepository

interface TermsAgreementJpaRepository : JpaRepository<TermsAgreement, Long> {
    fun findByMemberIdAndWithdrawnAtIsNull(memberId: Long): List<TermsAgreement>
}
