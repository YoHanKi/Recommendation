package com.whik.infrastructure.payment

import com.whik.domain.payment.Payment
import com.whik.domain.payment.PaymentStatus
import com.whik.domain.rental.RentalStatus
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface PaymentJpaRepository : JpaRepository<Payment, Long> {
    fun findByRentalId(rentalId: Long): Payment?

    /** 반납됐는데 결제가 없거나 아직 READY인 대여 (오래된 것부터) */
    @Query(
        """
        select r.id from Rental r
        where r.status = :ended and r.endedAt < :endedBefore
          and not exists (select p.id from Payment p where p.rentalId = r.id and p.status <> :ready)
        order by r.endedAt
        """,
    )
    fun findRentalIdsAwaitingPayment(
        ended: RentalStatus,
        ready: PaymentStatus,
        endedBefore: Instant,
        pageable: Pageable,
    ): List<Long>

    @Query(
        """
        select p.id from Payment p
        where p.status = :unknown or (p.status = :inProgress and p.attemptedAt < :attemptedBefore)
        order by p.id
        """,
    )
    fun findIdsToReconcile(
        unknown: PaymentStatus,
        inProgress: PaymentStatus,
        attemptedBefore: Instant,
        pageable: Pageable,
    ): List<Long>
}
