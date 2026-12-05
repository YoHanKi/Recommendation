package com.whik.domain.member

interface TermsAgreementRepository {
    fun saveAll(agreements: List<TermsAgreement>): List<TermsAgreement>

    fun save(agreement: TermsAgreement): TermsAgreement
}
