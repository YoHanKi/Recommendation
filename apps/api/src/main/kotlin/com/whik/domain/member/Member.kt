package com.whik.domain.member

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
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

    companion object {
        fun join(
            memberKey: String,
            at: Instant,
        ): Member = Member(memberKey, MemberStatus.ACTIVE, at)
    }
}

enum class MemberStatus {
    ACTIVE,
    SUSPENDED,
    WITHDRAWN,
}
