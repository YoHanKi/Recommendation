package com.whik.infrastructure.identity

import com.whik.domain.identity.DriverLicense
import com.whik.domain.identity.DriverLicenseRepository
import org.springframework.stereotype.Repository

@Repository
class DriverLicenseRepositoryAdapter(
    private val jpa: DriverLicenseJpaRepository,
) : DriverLicenseRepository {
    override fun save(license: DriverLicense): DriverLicense = jpa.save(license)

    override fun findByMemberId(memberId: Long): DriverLicense? = jpa.findByMemberId(memberId)

    override fun delete(license: DriverLicense) = jpa.delete(license)
}
