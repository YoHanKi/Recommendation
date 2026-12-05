package com.whik.domain.payment

import java.time.Instant

/**
 * PG 연동 포트. PG마다 구현이 하나씩 있고, 빌링키는 발급한 PG에서만 쓸 수 있다.
 */
interface PaymentGateway {
    val provider: PgProvider

    /** 카드 등록창을 열 준비. 토스는 서버가 할 일이 없고, 이지페이는 등록창 URL을 받아 온다. */
    fun startBillingKeyRegistration(request: RegistrationStartRequest): PgResult<RegistrationStart>

    fun issueBillingKey(request: BillingKeyIssueRequest): PgResult<IssuedBillingKey>

    fun approve(request: ApprovalRequest): PgResult<Approval>

    fun cancel(request: CancelRequest): PgResult<Cancellation>

    /** 응답을 받지 못한 승인 요청의 결과를 조회한다. */
    fun inquire(request: InquiryRequest): PgResult<Approval>
}

interface PaymentGatewayResolver {
    fun resolve(provider: PgProvider): PaymentGateway
}

/**
 * @property orderId 등록 주문 번호 (이지페이 shopOrderNo)
 * @property customerKey 토스 구매자 키 (이지페이는 null)
 */
data class RegistrationStartRequest(
    val orderId: String,
    val customerKey: String?,
)

/**
 * @property customerKey 토스 등록창에 넘길 구매자 키
 * @property authPageUrl 이지페이 등록창 주소
 */
data class RegistrationStart(
    val customerKey: String?,
    val authPageUrl: String?,
)

/**
 * @property authToken PG 등록창이 돌려준 일회성 인증 값 (토스 authKey, 이지페이 authorizationId)
 * @property customerKey 토스만 사용. 이지페이는 null
 * @property orderId 이지페이 등록 주문 번호(shopOrderNo). 토스는 null
 */
data class BillingKeyIssueRequest(
    val authToken: String,
    val customerKey: String?,
    val orderId: String?,
    val idempotencyKey: String,
    val requestedAt: Instant,
)

data class IssuedBillingKey(
    val billingKey: BillingKey,
    val cardCompany: String?,
    val maskedCardNumber: String?,
)

data class ApprovalRequest(
    val orderId: String,
    val orderName: String,
    val amount: Long,
    val billingKey: BillingKey,
    val customerKey: String?,
    val idempotencyKey: String,
    val requestedAt: Instant,
) {
    init {
        require(amount > 0) { "결제 금액은 0보다 커야 한다" }
    }
}

data class Approval(
    val pgPaymentKey: String,
    val approvedAmount: Long,
)

/**
 * @property amount null이면 전액 취소
 */
data class CancelRequest(
    val pgPaymentKey: String,
    val amount: Long?,
    val reason: String,
    val idempotencyKey: String,
    val requestedAt: Instant,
)

data class Cancellation(
    val canceledAmount: Long,
    val remainingAmount: Long?,
)

/**
 * @property idempotencyKey 원래 승인 요청에 쓴 키 (이지페이는 이 키로 조회한다)
 * @property originalRequestedAt 원래 승인 요청 시각 (이지페이는 요청 날짜가 필요하다)
 */
data class InquiryRequest(
    val orderId: String,
    val idempotencyKey: String,
    val originalRequestedAt: Instant,
)
