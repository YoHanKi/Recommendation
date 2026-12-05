package com.whik.domain.identity

interface DriverLicenseRepository {
    fun save(license: DriverLicense): DriverLicense

    fun findByMemberId(memberId: Long): DriverLicense?

    /** 탈퇴 시 파기 */
    fun delete(license: DriverLicense)
}
