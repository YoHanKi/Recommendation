package com.whik.infrastructure.identity

import com.whik.domain.identity.DriverLicense
import com.whik.domain.identity.DriverLicenseRepository
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface DriverLicenseJpaRepository : JpaRepository<DriverLicense, Long> {
    fun findByMemberId(memberId: Long): DriverLicense?
}

@Repository
class DriverLicenseRepositoryAdapter(
    private val jpa: DriverLicenseJpaRepository,
) : DriverLicenseRepository {
    override fun save(license: DriverLicense): DriverLicense = jpa.save(license)

    override fun findByMemberId(memberId: Long): DriverLicense? = jpa.findByMemberId(memberId)
}
