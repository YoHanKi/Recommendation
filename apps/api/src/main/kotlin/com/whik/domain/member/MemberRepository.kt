package com.whik.domain.member

interface MemberRepository {
    fun save(member: Member): Member

    fun findById(id: Long): Member?
}

interface TermsAgreementRepository {
    fun saveAll(agreements: List<TermsAgreement>): List<TermsAgreement>

    fun save(agreement: TermsAgreement): TermsAgreement
}
