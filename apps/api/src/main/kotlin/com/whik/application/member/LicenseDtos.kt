package com.whik.application.member

import com.whik.domain.identity.DriverLicense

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
