package com.whik.application.member

import com.whik.domain.identity.DriverLicense
import com.whik.domain.identity.DriverLicenseRepository
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.identity.LicenseNumber
import com.whik.domain.identity.LicenseVerifier
import com.whik.domain.member.TermsAgreement
import com.whik.domain.member.TermsAgreementRepository
import com.whik.domain.member.TermsType
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class LicenseService(
    private val identityRepository: IdentityVerificationRepository,
    private val licenseRepository: DriverLicenseRepository,
    private val termsAgreementRepository: TermsAgreementRepository,
    private val licenseVerifier: LicenseVerifier,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    /** 진위확인기관 호출은 트랜잭션 밖. 확인 결과가 유효하지 않아도 저장하고 상태로 돌려준다. */
    fun register(
        memberId: Long,
        command: LicenseCommand,
    ): LicenseResult {
        DriverLicense.requireUniqueIdConsent(command.uniqueIdConsent)
        val licenseNumber = LicenseNumber.of(command.licenseNumber)
        val identity = tx.read { identityRepository.findByMemberId(memberId) } ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)

        val checkResult = licenseVerifier.verify(identity.name, identity.birthDate, licenseNumber)

        val now = clock.instant()
        return tx.write {
            termsAgreementRepository.save(TermsAgreement.agree(memberId, TermsType.UNIQUE_ID_PROCESSING, now))
            val license =
                licenseRepository.findByMemberId(memberId)?.apply { applyCheck(licenseNumber, checkResult, now) }
                    ?: licenseRepository.save(DriverLicense.register(memberId, licenseNumber, checkResult, now))
            LicenseResult.from(license)
        }
    }
}

data class LicenseCommand(
    val licenseNumber: String,
    val uniqueIdConsent: Boolean,
) {
    override fun toString(): String = "LicenseCommand(licenseNumber=****, uniqueIdConsent=$uniqueIdConsent)"
}

data class LicenseResult(
    val status: String,
    val licenseType: String?,
    val maskedLicenseNumber: String,
    val nextVerificationAt: java.time.Instant,
) {
    companion object {
        fun from(license: DriverLicense): LicenseResult =
            LicenseResult(
                status = license.status.name,
                licenseType = license.licenseType?.name,
                maskedLicenseNumber = license.licenseNumber.masked(),
                nextVerificationAt = license.nextVerificationAt,
            )
    }
}
