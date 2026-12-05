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
 * 약관 동의 이력. 어느 버전에 언제 동의했는지 남긴다. 철회하면 지우지 않고 철회 시각을 남긴다.
 */
@Entity
@Table(name = "terms_agreements")
class TermsAgreement private constructor(
    memberId: Long,
    termsType: TermsType,
    termsVersion: String,
    agreedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var termsType: TermsType = termsType
        protected set

    @Column(nullable = false, updatable = false)
    var termsVersion: String = termsVersion
        protected set

    @Column(nullable = false, updatable = false)
    var agreedAt: Instant = agreedAt
        protected set

    var withdrawnAt: Instant? = null
        protected set

    fun isActive(): Boolean = withdrawnAt == null

    /** 동의 철회. 이력은 지우지 않고 철회 시각을 남긴다 */
    fun withdraw(at: Instant) {
        if (withdrawnAt == null) withdrawnAt = at
    }

    companion object {
        /** 지금 시행 중인 버전에 동의한다. */
        fun agree(
            memberId: Long,
            termsType: TermsType,
            at: Instant,
        ): TermsAgreement = TermsAgreement(memberId, termsType, termsType.currentVersion, at)
    }
}
