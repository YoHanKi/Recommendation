package com.whik.infrastructure.zone

import com.whik.domain.zone.ZoneViolation
import com.whik.domain.zone.ZoneViolationRepository
import org.springframework.stereotype.Repository

@Repository
class ZoneViolationRepositoryAdapter(
    private val jpa: ZoneViolationJpaRepository,
) : ZoneViolationRepository {
    override fun save(violation: ZoneViolation): ZoneViolation = jpa.save(violation)

    override fun findOpenByRentalId(rentalId: Long): ZoneViolation? = jpa.findFirstByRentalIdAndExitedAtIsNull(rentalId)

    override fun findByRentalId(rentalId: Long): List<ZoneViolation> = jpa.findByRentalIdOrderByEnteredAtAsc(rentalId)
}
