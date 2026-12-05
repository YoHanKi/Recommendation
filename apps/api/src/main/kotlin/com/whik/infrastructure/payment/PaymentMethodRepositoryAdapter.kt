package com.whik.infrastructure.payment

import com.whik.domain.payment.PaymentMethod
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.payment.PaymentMethodStatus
import org.springframework.stereotype.Repository

@Repository
class PaymentMethodRepositoryAdapter(
    private val jpa: PaymentMethodJpaRepository,
) : PaymentMethodRepository {
    override fun save(method: PaymentMethod): PaymentMethod = jpa.save(method)

    override fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethod? = jpa.findByIdAndMemberId(id, memberId)

    override fun findLatestActive(memberId: Long): PaymentMethod? =
        jpa.findFirstByMemberIdAndStatusOrderByRegisteredAtDescIdDesc(memberId, PaymentMethodStatus.ACTIVE)

    override fun findActiveByMemberId(memberId: Long): List<PaymentMethod> = jpa.findByMemberIdAndStatus(memberId, PaymentMethodStatus.ACTIVE)
}
