package com.whik.presentation.member

import com.whik.application.member.LicenseCommand
import com.whik.application.member.LicenseResult
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import java.time.Instant

/**
 * @property licenseNumber 12자리 (하이픈 허용: 11-23-123456-78)
 * @property uniqueIdConsent 고유식별정보 처리 동의
 */
data class LicenseRequest(
    @field:Pattern(regexp = "^\\d{2}-?\\d{2}-?\\d{6}-?\\d{2}$") val licenseNumber: String,
    @field:NotNull val uniqueIdConsent: Boolean?,
) {
    fun toCommand(): LicenseCommand = LicenseCommand(licenseNumber, uniqueIdConsent == true)

    override fun toString(): String = "LicenseRequest(licenseNumber=****, uniqueIdConsent=$uniqueIdConsent)"
}

data class LicenseResponse(
    val status: String,
    val licenseType: String?,
    val maskedLicenseNumber: String,
    val nextVerificationAt: Instant,
) {
    companion object {
        fun from(result: LicenseResult): LicenseResponse =
            LicenseResponse(result.status, result.licenseType, result.maskedLicenseNumber, result.nextVerificationAt)
    }
}
