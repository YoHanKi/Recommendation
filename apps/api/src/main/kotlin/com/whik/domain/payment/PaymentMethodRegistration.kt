package com.whik.domain.payment

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

/**
 * 카드 등록 시도. 등록창을 열 때 서버가 주문 번호와 구매자 키를 발급해 저장해 둔다.
 * 완료 요청은 이 ID만 받는다. 앱이 키를 직접 보내게 하면 남의 키를 넣는 위조를 막을 수 없다.
 */
@Entity
@Table(name = "payment_method_registrations")
class PaymentMethodRegistration private constructor(
    memberId: Long,
    pgProvider: PgProvider,
    orderId: String,
    customerKey: String?,
    startedAt: Instant,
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

    @Column(nullable = false, unique = true, updatable = false)
    var orderId: String = orderId
        protected set

    @Column(updatable = false)
    var customerKey: String? = customerKey
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: RegistrationStatus = RegistrationStatus.STARTED
        protected set

    @Column(nullable = false, updatable = false)
    var startedAt: Instant = startedAt
        protected set

    var completedAt: Instant? = null
        protected set

    /** 끝난 등록에 다시 완료를 요청하면 찾을 수 없는 것으로 다룬다. */
    fun ensurePending() {
        if (status != RegistrationStatus.STARTED) throw WhikException(ErrorCode.PAYMENT_METHOD_REGISTRATION_NOT_FOUND)
    }

    fun startRequest(): RegistrationStartRequest = RegistrationStartRequest(orderId, customerKey)

    fun issueRequest(
        authToken: String,
        at: Instant,
    ): BillingKeyIssueRequest =
        BillingKeyIssueRequest(
            authToken = authToken,
            customerKey = customerKey,
            orderId = orderId,
            idempotencyKey = newKey(),
            requestedAt = at,
        )

    /** 발급된 빌링키로 카드를 만들고 등록을 끝낸다. */
    fun complete(
        issued: IssuedBillingKey,
        at: Instant,
    ): PaymentMethod {
        ensurePending()
        status = RegistrationStatus.COMPLETED
        completedAt = at
        return PaymentMethod.register(memberId, pgProvider, issued, customerKey, at)
    }

    companion object {
        fun start(
            memberId: Long,
            pgProvider: PgProvider,
            at: Instant,
        ): PaymentMethodRegistration =
            PaymentMethodRegistration(
                memberId = memberId,
                pgProvider = pgProvider,
                orderId = newKey(),
                // 토스는 결제할 때 빌링키와 함께 구매자 키가 필요하다. 이지페이는 쓰지 않는다
                customerKey = if (pgProvider == PgProvider.TOSS_PAYMENTS) newKey() else null,
                startedAt = at,
            )

        /** PG 주문 번호·멱등 키 길이 제한을 넘지 않게 하이픈 없는 UUID(32자)를 쓴다. */
        private fun newKey(): String = UUID.randomUUID().toString().replace("-", "")
    }
}

enum class RegistrationStatus {
    STARTED,
    COMPLETED,
}
