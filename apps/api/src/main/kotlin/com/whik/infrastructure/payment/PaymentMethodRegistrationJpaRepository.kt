package com.whik.infrastructure.payment

import com.whik.domain.payment.PaymentMethodRegistration
import org.springframework.data.jpa.repository.JpaRepository

interface PaymentMethodRegistrationJpaRepository : JpaRepository<PaymentMethodRegistration, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethodRegistration?
}
