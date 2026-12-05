package com.whik.infrastructure.rental

import com.whik.domain.rental.RentalPause
import org.springframework.data.jpa.repository.JpaRepository

interface RentalPauseJpaRepository : JpaRepository<RentalPause, Long> {
    fun findByRentalIdOrderByStartedAtAsc(rentalId: Long): List<RentalPause>

    fun findFirstByRentalIdAndEndedAtIsNull(rentalId: Long): RentalPause?
}
