package com.whik.infrastructure.payment.toss

import com.whik.domain.payment.Approval
import com.whik.domain.payment.ApprovalRequest
import com.whik.domain.payment.BillingKey
import com.whik.domain.payment.BillingKeyIssueRequest
import com.whik.domain.payment.CancelRequest
import com.whik.domain.payment.Cancellation
import com.whik.domain.payment.InquiryRequest
import com.whik.domain.payment.IssuedBillingKey
import com.whik.domain.payment.PaymentGateway
import com.whik.domain.payment.PgProvider
import com.whik.domain.payment.PgResult
import com.whik.domain.payment.RegistrationStart
import com.whik.domain.payment.RegistrationStartRequest
import com.whik.infrastructure.payment.PgCallGuard
import org.springframework.stereotype.Component

@Component
class TossPaymentsGateway(
    private val client: TossPaymentsClient,
    private val guard: PgCallGuard,
) : PaymentGateway {
    override val provider = PgProvider.TOSS_PAYMENTS

    /** 토스는 앱이 SDK로 등록창을 연다. 서버는 구매자 키만 넘기면 된다. */
    override fun startBillingKeyRegistration(request: RegistrationStartRequest): PgResult<RegistrationStart> {
        val customerKey = requireNotNull(request.customerKey) { "토스 카드 등록에는 customerKey가 필요하다" }
        return PgResult.Success(RegistrationStart(customerKey = customerKey, authPageUrl = null))
    }

    override fun issueBillingKey(request: BillingKeyIssueRequest): PgResult<IssuedBillingKey> {
        val customerKey = requireNotNull(request.customerKey) { "토스 빌링키 발급에는 customerKey가 필요하다" }
        return guard.call(CIRCUIT_BREAKER) {
            val response = client.issueBillingKey(request.idempotencyKey, TossBillingKeyIssueRequest(request.authToken, customerKey))
            PgResult.Success(IssuedBillingKey(BillingKey(response.billingKey), response.cardCompany, response.cardNumber))
        }
    }

    override fun approve(request: ApprovalRequest): PgResult<Approval> {
        val customerKey = requireNotNull(request.customerKey) { "토스 결제에는 customerKey가 필요하다" }
        return guard.call(CIRCUIT_BREAKER) {
            val response =
                client.approveBilling(
                    request.billingKey.value,
                    request.idempotencyKey,
                    TossBillingApproveRequest(customerKey, request.amount, request.orderId, request.orderName),
                )
            toApproval(response)
        }
    }

    override fun cancel(request: CancelRequest): PgResult<Cancellation> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.cancel(request.pgPaymentKey, request.idempotencyKey, TossCancelRequest(request.reason, request.amount))
            val canceled = response.cancels?.lastOrNull()?.cancelAmount ?: (request.amount ?: response.totalAmount)
            PgResult.Success(Cancellation(canceled, response.balanceAmount))
        }

    override fun inquire(request: InquiryRequest): PgResult<Approval> =
        guard.call(CIRCUIT_BREAKER) { toApproval(client.findByOrderId(request.orderId)) }

    private fun toApproval(response: TossPaymentResponse): PgResult<Approval> =
        if (response.status == STATUS_DONE) {
            PgResult.Success(Approval(response.paymentKey, response.totalAmount))
        } else {
            PgResult.Declined(response.status, "승인 완료 상태가 아니다: ${response.status}")
        }

    companion object {
        const val CIRCUIT_BREAKER = "toss-payments"
        private const val STATUS_DONE = "DONE"
    }
}
