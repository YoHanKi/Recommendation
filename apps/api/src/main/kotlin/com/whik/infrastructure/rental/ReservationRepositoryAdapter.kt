package com.whik.infrastructure.rental

import com.whik.domain.rental.Reservation
import com.whik.domain.rental.ReservationRepository
import com.whik.domain.rental.ReservationStatus
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class ReservationRepositoryAdapter(
    private val jpa: ReservationJpaRepository,
) : ReservationRepository {
    override fun save(reservation: Reservation): Reservation = jpa.save(reservation)

    override fun findById(id: Long): Reservation? = jpa.findById(id).orElse(null)

    override fun findActiveByMemberId(memberId: Long): Reservation? = jpa.findFirstByMemberIdAndStatus(memberId, ReservationStatus.ACTIVE)

    override fun findOverdueIds(
        at: Instant,
        limit: Int,
    ): List<Long> = jpa.findOverdueIds(ReservationStatus.ACTIVE, at, PageRequest.of(0, limit))
}
