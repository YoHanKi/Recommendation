package com.whik.domain.identity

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
import java.time.Duration
import java.time.Instant

/**
 * 운전면허와 마지막 진위 확인 결과. 확인 결과가 유효하지 않아도 저장한다 (언제 어떤 결과였는지 남긴다).
 * 대여 자격은 [isValidAt]으로 판단한다.
 */
@Entity
@Table(name = "driver_licenses")
class DriverLicense private constructor(
    memberId: Long,
    licenseNumber: LicenseNumber,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Column(nullable = false)
    var licenseNumber: LicenseNumber = licenseNumber
        protected set

    @Enumerated(EnumType.STRING)
    var licenseType: LicenseType? = null
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: LicenseStatus = LicenseStatus.VERIFICATION_FAILED
        protected set

    @Column(nullable = false)
    var verifiedAt: Instant = Instant.EPOCH
        protected set

    @Column(nullable = false)
    var nextVerificationAt: Instant = Instant.EPOCH
        protected set

    /** 마지막 확인이 유효였고, 재확인 시점이 지나지 않았다. */
    fun isValidAt(at: Instant): Boolean = status == LicenseStatus.VERIFIED && at.isBefore(nextVerificationAt)

    /** 다시 등록하면 번호와 확인 결과를 새로 쓴다. */
    fun applyCheck(
        licenseNumber: LicenseNumber,
        result: LicenseCheckResult,
        at: Instant,
    ) {
        this.licenseNumber = licenseNumber
        this.licenseType = (result as? LicenseCheckResult.Valid)?.licenseType
        this.status = result.status
        this.verifiedAt = at
        this.nextVerificationAt = at.plus(REVERIFY_INTERVAL)
    }

    companion object {
        /** 면허는 나중에 정지·취소될 수 있어 주기적으로 다시 확인한다. 이 서비스의 가정값. */
        val REVERIFY_INTERVAL: Duration = Duration.ofDays(90)

        fun register(
            memberId: Long,
            licenseNumber: LicenseNumber,
            result: LicenseCheckResult,
            at: Instant,
        ): DriverLicense = DriverLicense(memberId, licenseNumber).apply { applyCheck(licenseNumber, result, at) }

        /** 고유식별정보(면허번호)는 별도 동의가 있어야 받을 수 있다 (개인정보보호법 제24조). */
        fun requireUniqueIdConsent(consented: Boolean) {
            if (!consented) throw WhikException(ErrorCode.UNIQUE_ID_CONSENT_REQUIRED)
        }
    }
}

/** 어느 종류든 원동기장치자전거(개인형 이동장치)를 운전할 수 있다. */
enum class LicenseType {
    CLASS1_LARGE,
    CLASS1_ORDINARY,
    CLASS2_ORDINARY,
    CLASS2_SMALL,
    MOTORIZED_BICYCLE,
}

enum class LicenseStatus {
    VERIFIED,
    EXPIRED,
    SUSPENDED_OR_REVOKED,
    VERIFICATION_FAILED,
}

/** 운전면허 진위확인 결과 */
sealed interface LicenseCheckResult {
    val status: LicenseStatus

    data class Valid(
        val licenseType: LicenseType,
    ) : LicenseCheckResult {
        override val status = LicenseStatus.VERIFIED
    }

    data class Invalid(
        override val status: LicenseStatus,
    ) : LicenseCheckResult {
        init {
            require(status != LicenseStatus.VERIFIED)
        }
    }
}

/** 운전면허 진위확인 포트 (도로교통공단). 계약이 필요해서 지금은 가짜 구현만 있다. */
interface LicenseVerifier {
    fun verify(
        name: PersonName,
        birthDate: BirthDate,
        licenseNumber: LicenseNumber,
    ): LicenseCheckResult
}

interface DriverLicenseRepository {
    fun save(license: DriverLicense): DriverLicense

    fun findByMemberId(memberId: Long): DriverLicense?
}
