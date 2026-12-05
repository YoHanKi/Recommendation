package com.whik.domain.payment

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 등록한 카드. 카드번호는 받지 않고 PG가 발급한 빌링키(암호화 저장)와 카드사·뒤 4자리만 둔다.
 * 빌링키는 발급한 PG에서만 쓸 수 있어서 [pgProvider]를 함께 든다.
 */
@Entity
@Table(name = "payment_methods")
class PaymentMethod private constructor(
    memberId: Long,
    pgProvider: PgProvider,
    billingKey: BillingKey,
    pgCustomerKey: String?,
    cardCompany: String?,
    cardLast4: String?,
    registeredAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var pgProvider: PgProvider = pgProvider
        protected set

    /** 삭제하면 지운다 (null) */
    var billingKey: BillingKey? = billingKey
        protected set

    var pgCustomerKey: String? = pgCustomerKey
        protected set

    var cardCompany: String? = cardCompany
        protected set

    var cardLast4: String? = cardLast4
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PaymentMethodStatus = PaymentMethodStatus.ACTIVE
        protected set

    @Column(nullable = false, updatable = false)
    var registeredAt: Instant = registeredAt
        protected set

    var deletedAt: Instant? = null
        protected set

    fun isActive(): Boolean = status == PaymentMethodStatus.ACTIVE

    /**
     * 카드 삭제. 결제 기록이 이 행을 참조하므로 행은 남기고, 결제 자격 증명과 카드 정보는 파기한다.
     * TODO: PG 쪽 빌링키 삭제 API 연동 (분류표: 카드 삭제 시 PG에서도 삭제)
     */
    fun delete(at: Instant) {
        if (!isActive()) return
        status = PaymentMethodStatus.DELETED
        deletedAt = at
        billingKey = null
        pgCustomerKey = null
        cardCompany = null
        cardLast4 = null
    }

    /** 이 카드로 결제 승인 요청을 만든다. */
    fun approvalRequest(
        orderId: String,
        orderName: String,
        amount: Long,
        idempotencyKey: String,
        at: Instant,
    ): ApprovalRequest {
        val key = checkNotNull(billingKey) { "삭제된 카드로 결제할 수 없다" }
        return ApprovalRequest(orderId, orderName, amount, key, pgCustomerKey, idempotencyKey, at)
    }

    companion object {
        fun register(
            memberId: Long,
            pgProvider: PgProvider,
            issued: IssuedBillingKey,
            customerKey: String?,
            at: Instant,
        ): PaymentMethod =
            PaymentMethod(
                memberId = memberId,
                pgProvider = pgProvider,
                billingKey = issued.billingKey,
                pgCustomerKey = customerKey,
                cardCompany = issued.cardCompany,
                cardLast4 = last4Of(issued.maskedCardNumber),
                registeredAt = at,
            )

        /** PG가 준 마스킹 카드번호(예: 433012******1234)의 끝 4자리. 숫자가 아니면 저장하지 않는다. */
        private fun last4Of(masked: String?): String? = masked?.takeLast(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    }
}

enum class PaymentMethodStatus {
    ACTIVE,
    DELETED,
}

interface PaymentMethodRepository {
    fun save(method: PaymentMethod): PaymentMethod

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethod?

    /** 결제에 쓸 카드: 가장 최근에 등록한 사용 중인 카드 */
    fun findLatestActive(memberId: Long): PaymentMethod?
}

interface PaymentMethodRegistrationRepository {
    fun save(registration: PaymentMethodRegistration): PaymentMethodRegistration

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethodRegistration?
}
