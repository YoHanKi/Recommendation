package com.whik.infrastructure.member

import com.whik.domain.member.TermsAgreement
import com.whik.domain.member.TermsAgreementRepository
import org.springframework.stereotype.Repository

@Repository
class TermsAgreementRepositoryAdapter(
    private val jpa: TermsAgreementJpaRepository,
) : TermsAgreementRepository {
    override fun saveAll(agreements: List<TermsAgreement>): List<TermsAgreement> = jpa.saveAll(agreements)

    override fun save(agreement: TermsAgreement): TermsAgreement = jpa.save(agreement)

    override fun findActiveByMemberId(memberId: Long): List<TermsAgreement> = jpa.findByMemberIdAndWithdrawnAtIsNull(memberId)
}
