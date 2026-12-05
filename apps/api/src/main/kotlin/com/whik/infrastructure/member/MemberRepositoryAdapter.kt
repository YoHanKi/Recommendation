package com.whik.infrastructure.member

import com.whik.domain.member.Member
import com.whik.domain.member.MemberRepository
import org.springframework.stereotype.Repository

@Repository
class MemberRepositoryAdapter(
    private val jpa: MemberJpaRepository,
) : MemberRepository {
    override fun save(member: Member): Member = jpa.save(member)

    override fun findById(id: Long): Member? = jpa.findById(id).orElse(null)

    override fun findByReferralCode(referralCode: String): Member? = jpa.findByReferralCode(referralCode)
}
