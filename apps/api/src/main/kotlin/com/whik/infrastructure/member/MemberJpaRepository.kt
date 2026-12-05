package com.whik.infrastructure.member

import com.whik.domain.member.Member
import org.springframework.data.jpa.repository.JpaRepository

interface MemberJpaRepository : JpaRepository<Member, Long> {
    fun findByReferralCode(referralCode: String): Member?
}
