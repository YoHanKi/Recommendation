package com.whik.domain.rental

interface RentalPauseRepository {
    fun save(pause: RentalPause): RentalPause

    fun findByRentalId(rentalId: Long): List<RentalPause>

    fun findOpenByRentalId(rentalId: Long): RentalPause?
}
