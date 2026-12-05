package com.whik.domain.rental

interface RentalRepository {
    fun save(rental: Rental): Rental

    fun findById(id: Long): Rental?

    /** 기기의 탈 수 있는 상태(ACTIVE) 대여 */
    fun findActiveByDeviceId(deviceId: Long): Rental?

    fun existsByMemberIdAndStatusIn(
        memberId: Long,
        statuses: Collection<RentalStatus>,
    ): Boolean
}
