package com.whik.infrastructure.member

import com.whik.domain.member.Member
import com.whik.domain.member.MemberRepository
import com.whik.domain.member.TermsAgreement
import com.whik.domain.member.TermsAgreementRepository
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface MemberJpaRepository : JpaRepository<Member, Long>

@Repository
class MemberRepositoryAdapter(
    private val jpa: MemberJpaRepository,
) : MemberRepository {
    override fun save(member: Member): Member = jpa.save(member)

    override fun findById(id: Long): Member? = jpa.findById(id).orElse(null)
}

interface TermsAgreementJpaRepository : JpaRepository<TermsAgreement, Long>

@Repository
class TermsAgreementRepositoryAdapter(
    private val jpa: TermsAgreementJpaRepository,
) : TermsAgreementRepository {
    override fun saveAll(agreements: List<TermsAgreement>): List<TermsAgreement> = jpa.saveAll(agreements)

    override fun save(agreement: TermsAgreement): TermsAgreement = jpa.save(agreement)
}
