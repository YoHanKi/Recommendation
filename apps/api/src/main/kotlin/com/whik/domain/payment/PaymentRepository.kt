package com.whik.domain.payment

import java.time.Instant

interface PaymentRepository {
    fun save(payment: Payment): Payment

    fun findById(id: Long): Payment?

    fun findByRentalId(rentalId: Long): Payment?

    /** 반납([endedBefore] 이전)됐는데 결제가 시작되지 않은(결제 없음 또는 READY) 대여 ID */
    fun findRentalIdsAwaitingPayment(
        endedBefore: Instant,
        limit: Int,
    ): List<Long>

    /** 결과를 모르는 결제: UNKNOWN, 또는 [attemptedBefore] 전에 시작해 IN_PROGRESS로 멈춘 결제 */
    fun findIdsToReconcile(
        attemptedBefore: Instant,
        limit: Int,
    ): List<Long>
}
