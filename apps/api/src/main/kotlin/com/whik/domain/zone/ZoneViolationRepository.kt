package com.whik.domain.zone

interface ZoneViolationRepository {
    fun save(violation: ZoneViolation): ZoneViolation

    fun findOpenByRentalId(rentalId: Long): ZoneViolation?

    fun findByRentalId(rentalId: Long): List<ZoneViolation>
}
