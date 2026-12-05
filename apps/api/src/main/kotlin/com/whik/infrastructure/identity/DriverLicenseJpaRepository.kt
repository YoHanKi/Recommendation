package com.whik.infrastructure.identity

import com.whik.domain.identity.DriverLicense
import org.springframework.data.jpa.repository.JpaRepository

interface DriverLicenseJpaRepository : JpaRepository<DriverLicense, Long> {
    fun findByMemberId(memberId: Long): DriverLicense?
}
