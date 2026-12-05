package com.whik.infrastructure.payment

import com.whik.domain.payment.BillingKey
import com.whik.domain.payment.PaymentMethod
import com.whik.domain.payment.PaymentMethodRegistration
import com.whik.domain.payment.PaymentMethodRegistrationRepository
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.payment.PaymentMethodStatus
import com.whik.support.crypto.EncryptedAttributeConverter
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface PaymentMethodJpaRepository : JpaRepository<PaymentMethod, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethod?

    fun findFirstByMemberIdAndStatusOrderByRegisteredAtDescIdDesc(
        memberId: Long,
        status: PaymentMethodStatus,
    ): PaymentMethod?
}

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
}

interface PaymentMethodRegistrationJpaRepository : JpaRepository<PaymentMethodRegistration, Long> {
    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethodRegistration?
}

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

/** 빌링키 암호화. 이지페이 빌링키는 그것만으로 결제가 되므로 유출 위험이 특히 크다. */
@Immutable
@Converter(autoApply = true)
class BillingKeyConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<BillingKey>(cipher, { it.value }, ::BillingKey)
