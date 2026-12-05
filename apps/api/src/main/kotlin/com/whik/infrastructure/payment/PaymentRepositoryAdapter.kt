package com.whik.infrastructure.payment

import com.whik.domain.payment.Payment
import com.whik.domain.payment.PaymentRepository
import com.whik.domain.payment.PaymentStatus
import com.whik.domain.rental.RentalStatus
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PaymentRepositoryAdapter(
    private val jpa: PaymentJpaRepository,
) : PaymentRepository {
    override fun save(payment: Payment): Payment = jpa.save(payment)

    override fun findById(id: Long): Payment? = jpa.findById(id).orElse(null)

    override fun findByRentalId(rentalId: Long): Payment? = jpa.findByRentalId(rentalId)

    override fun findRentalIdsAwaitingPayment(
        endedBefore: Instant,
        limit: Int,
    ): List<Long> = jpa.findRentalIdsAwaitingPayment(RentalStatus.ENDED, PaymentStatus.READY, endedBefore, PageRequest.of(0, limit))

    override fun findIdsToReconcile(
        attemptedBefore: Instant,
        limit: Int,
    ): List<Long> = jpa.findIdsToReconcile(PaymentStatus.UNKNOWN, PaymentStatus.IN_PROGRESS, attemptedBefore, PageRequest.of(0, limit))
}
