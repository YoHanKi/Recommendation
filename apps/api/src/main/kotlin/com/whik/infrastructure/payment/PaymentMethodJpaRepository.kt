package com.whik.infrastructure.payment

import com.whik.domain.payment.PaymentMethod
import com.whik.domain.payment.PaymentMethodStatus
import org.springframework.data.jpa.repository.JpaRepository

interface PaymentMethodJpaRepository : JpaRepository<PaymentMethod, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethod?

    fun findByMemberIdAndStatus(
        memberId: Long,
        status: PaymentMethodStatus,
    ): List<PaymentMethod>

    fun findFirstByMemberIdAndStatusOrderByRegisteredAtDescIdDesc(
        memberId: Long,
        status: PaymentMethodStatus,
    ): PaymentMethod?
}
