package com.whik.domain.member

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.security.SecureRandom
import java.time.Instant

/**
 * 회원. 개인정보는 들고 있지 않다 (본인인증 결과는 IdentityVerification).
 *
 * @property memberKey 외부에 보여도 되는 회원 식별자(UUID). 순번 ID를 외부에 노출하지 않으려고 둔다
 */
@Entity
@Table(name = "members")
class Member private constructor(
    memberKey: String,
    referralCode: String,
    status: MemberStatus,
    joinedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, unique = true, updatable = false)
    var memberKey: String = memberKey
        protected set

    /** 친구 초대 코드 (8자, 헷갈리는 글자 0·O·1·I 제외) */
    @Column(nullable = false, unique = true, updatable = false)
    var referralCode: String = referralCode
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: MemberStatus = status
        protected set

    @Column(nullable = false, updatable = false)
    var joinedAt: Instant = joinedAt
        protected set

    var withdrawnAt: Instant? = null
        protected set

    fun isActive(): Boolean = status == MemberStatus.ACTIVE

    /** 탈퇴. 개인정보 파기는 MemberWithdrawal이 함께 한다 */
    fun withdraw(at: Instant) {
        check(status != MemberStatus.WITHDRAWN) { "이미 탈퇴한 회원이다" }
        status = MemberStatus.WITHDRAWN
        withdrawnAt = at
    }

    companion object {
        private const val REFERRAL_CODE_LENGTH = 8
        private const val REFERRAL_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val random = SecureRandom()

        /** 초대 코드가 다른 회원과 겹치면 unique 제약이 막는다 (32^8 ≈ 1.1조 가지라 드물다) */
        fun join(
            memberKey: String,
            at: Instant,
        ): Member = Member(memberKey, newReferralCode(), MemberStatus.ACTIVE, at)

        private fun newReferralCode(): String =
            (1..REFERRAL_CODE_LENGTH).map { REFERRAL_ALPHABET[random.nextInt(REFERRAL_ALPHABET.length)] }.joinToString("")
    }
}
