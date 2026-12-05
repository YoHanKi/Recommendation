package com.whik.infrastructure.rental

import com.whik.domain.rental.Reservation
import com.whik.domain.rental.ReservationStatus
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ReservationJpaRepository : JpaRepository<Reservation, Long> {
    fun findFirstByMemberIdAndStatus(
        memberId: Long,
        status: ReservationStatus,
    ): Reservation?

    @Query("select r.id from Reservation r where r.status = :status and r.expiresAt <= :at order by r.id")
    fun findOverdueIds(
        status: ReservationStatus,
        at: Instant,
        pageable: Pageable,
    ): List<Long>
}
