package com.whik.infrastructure.payment

import com.whik.domain.payment.PaymentMethodRegistration
import com.whik.domain.payment.PaymentMethodRegistrationRepository
import org.springframework.stereotype.Repository

@Repository
class PaymentMethodRegistrationRepositoryAdapter(
    private val jpa: PaymentMethodRegistrationJpaRepository,
) : PaymentMethodRegistrationRepository {
    override fun save(registration: PaymentMethodRegistration): PaymentMethodRegistration = jpa.save(registration)

    override fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethodRegistration? = jpa.findByIdAndMemberId(id, memberId)
}
