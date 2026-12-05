package com.whik.domain.rental

interface RentalRepository {
    fun save(rental: Rental): Rental

    fun findById(id: Long): Rental?

    fun existsByMemberIdAndStatus(
        memberId: Long,
        status: RentalStatus,
    ): Boolean
}
