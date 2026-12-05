package com.whik.infrastructure.rental

import com.whik.domain.rental.RentalPause
import com.whik.domain.rental.RentalPauseRepository
import org.springframework.stereotype.Repository

@Repository
class RentalPauseRepositoryAdapter(
    private val jpa: RentalPauseJpaRepository,
) : RentalPauseRepository {
    override fun save(pause: RentalPause): RentalPause = jpa.save(pause)

    override fun findByRentalId(rentalId: Long): List<RentalPause> = jpa.findByRentalIdOrderByStartedAtAsc(rentalId)

    override fun findOpenByRentalId(rentalId: Long): RentalPause? = jpa.findFirstByRentalIdAndEndedAtIsNull(rentalId)
}
