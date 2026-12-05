package com.whik.domain.payment

interface PaymentMethodRegistrationRepository {
    fun save(registration: PaymentMethodRegistration): PaymentMethodRegistration

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethodRegistration?
}
