package com.whik.domain.member

interface TermsAgreementRepository {
    fun saveAll(agreements: List<TermsAgreement>): List<TermsAgreement>

    fun save(agreement: TermsAgreement): TermsAgreement

    /** 철회하지 않은 동의 */
    fun findActiveByMemberId(memberId: Long): List<TermsAgreement>
}
