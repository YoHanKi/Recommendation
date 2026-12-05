package com.whik.domain.identity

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
