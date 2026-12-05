package com.whik.domain.rental

import java.time.Instant

interface ReservationRepository {
    fun save(reservation: Reservation): Reservation

    fun findById(id: Long): Reservation?

    /** 상태가 ACTIVE인 예약 (시간이 지났을 수 있다) */
    fun findActiveByMemberId(memberId: Long): Reservation?

    /** 상태는 ACTIVE인데 시간이 지난 예약 ID */
    fun findOverdueIds(
        at: Instant,
        limit: Int,
    ): List<Long>
}
