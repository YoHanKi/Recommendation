package com.whik.domain.identity

/** 운전면허 진위확인 포트 (도로교통공단). 계약이 필요해서 지금은 가짜 구현만 있다. */
interface LicenseVerifier {
    fun verify(
        name: PersonName,
        birthDate: BirthDate,
        licenseNumber: LicenseNumber,
    ): LicenseCheckResult
}
