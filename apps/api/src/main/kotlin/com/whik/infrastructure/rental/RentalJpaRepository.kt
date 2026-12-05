package com.whik.infrastructure.rental

import com.whik.domain.rental.Rental
import com.whik.domain.rental.RentalStatus
import org.springframework.data.jpa.repository.JpaRepository

interface RentalJpaRepository : JpaRepository<Rental, Long> {
    fun existsByMemberIdAndStatusIn(
        memberId: Long,
        statuses: Collection<RentalStatus>,
    ): Boolean
}
