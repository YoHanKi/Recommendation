package com.whik.domain.rental

interface RentalRepository {
    fun save(rental: Rental): Rental

    fun findById(id: Long): Rental?

    fun existsByMemberIdAndStatusIn(
        memberId: Long,
        statuses: Collection<RentalStatus>,
    ): Boolean
}
