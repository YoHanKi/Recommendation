package com.whik.infrastructure.rental

import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalRepository
import com.whik.domain.rental.RentalStatus
import org.springframework.stereotype.Repository

@Repository
class RentalRepositoryAdapter(
    private val jpa: RentalJpaRepository,
) : RentalRepository {
    override fun save(rental: Rental): Rental = jpa.save(rental)

    override fun findById(id: Long): Rental? = jpa.findById(id).orElse(null)

    override fun findActiveByDeviceId(deviceId: Long): Rental? = jpa.findFirstByDeviceIdAndStatus(deviceId, RentalStatus.ACTIVE)

    override fun existsByMemberIdAndStatusIn(
        memberId: Long,
        statuses: Collection<RentalStatus>,
    ): Boolean = jpa.existsByMemberIdAndStatusIn(memberId, statuses)
}
