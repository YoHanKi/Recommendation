package com.whik.domain.member

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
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

    companion object {
        /** 지금 시행 중인 버전에 동의한다. */
        fun agree(
            memberId: Long,
            termsType: TermsType,
            at: Instant,
        ): TermsAgreement = TermsAgreement(memberId, termsType, termsType.currentVersion, at)
    }
}

/**
 * @property requiredForJoin 가입에 필요한 약관인가
 */
enum class TermsType(
    val requiredForJoin: Boolean,
    val currentVersion: String,
) {
    SERVICE(true, "2026-12-01"),
    PRIVACY_COLLECTION(true, "2026-12-01"),
    LOCATION_BASED_SERVICE(true, "2026-12-01"),

    /** 고유식별정보(운전면허번호) 처리 동의. 가입이 아니라 면허 등록 때 받는다 (개인정보보호법 제24조). */
    UNIQUE_ID_PROCESSING(false, "2026-12-01"),
    MARKETING(false, "2026-12-01"),
    ;

    companion object {
        val REQUIRED_FOR_JOIN: Set<TermsType> = entries.filter { it.requiredForJoin }.toSet()

        fun parseAll(names: Collection<String>): Set<TermsType> =
            names.mapTo(mutableSetOf()) { name ->
                entries.find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 약관 종류")
            }
    }
}
