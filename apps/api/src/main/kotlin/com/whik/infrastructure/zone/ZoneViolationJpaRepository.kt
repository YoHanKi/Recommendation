package com.whik.infrastructure.zone

import com.whik.domain.zone.ZoneViolation
import org.springframework.data.jpa.repository.JpaRepository

interface ZoneViolationJpaRepository : JpaRepository<ZoneViolation, Long> {
    fun findFirstByRentalIdAndExitedAtIsNull(rentalId: Long): ZoneViolation?

    fun findByRentalIdOrderByEnteredAtAsc(rentalId: Long): List<ZoneViolation>
}
