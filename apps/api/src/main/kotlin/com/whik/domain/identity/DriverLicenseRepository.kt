package com.whik.domain.identity

interface DriverLicenseRepository {
    fun save(license: DriverLicense): DriverLicense

    fun findByMemberId(memberId: Long): DriverLicense?
}
