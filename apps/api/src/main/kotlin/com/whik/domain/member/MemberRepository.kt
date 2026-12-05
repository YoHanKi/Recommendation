package com.whik.domain.member

interface MemberRepository {
    fun save(member: Member): Member

    fun findById(id: Long): Member?

    fun findByReferralCode(referralCode: String): Member?
}
