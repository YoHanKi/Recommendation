package com.whik.infrastructure.payment.toss

import com.whik.domain.payment.Approval
import com.whik.domain.payment.ApprovalRequest
import com.whik.domain.payment.BillingKey
import com.whik.domain.payment.BillingKeyIssueRequest
import com.whik.domain.payment.CancelCheck
import com.whik.domain.payment.CancelInquiryRequest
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

    /**
     * 결과를 모르는 취소: paymentKey로 결제를 조회해 남은 금액(balanceAmount)만 돌려준다. 반영 여부는 도메인이 우리 잔액과 비교해 정한다.
     *
     * - 결제 조회 `GET /v1/payments/{paymentKey}`의 Payment 객체는 balanceAmount(취소할 수 있는 남은 금액)와 cancels(취소 이력)를 준다.
     *   https://docs.tosspayments.com/reference
     * - cancels에는 우리 요청과 맞춰 볼 값이 없다. transactionKey는 토스가 발급해 응답을 못 받은 우리는 모르고,
     *   cancelRequestId는 비동기 결제 전용이라 빌링 결제에서는 항상 null이다 (같은 문서의 Cancel 객체)
     * - 같은 Idempotency-Key로 취소를 다시 보내는 것은 조회가 아니다. 문서는 "처리된 요청이면 첫 응답과 같은 응답"(15일 유효)이라고만 하고,
     *   첫 요청이 도착하지 않았으면 그 재전송이 실제 취소가 된다. 대사는 돈을 움직이지 않으므로 쓰지 않는다.
     *   https://docs.tosspayments.com/reference/using-api/idempotency-key
     */
    override fun inquireCancel(request: CancelInquiryRequest): PgResult<CancelCheck> =
        guard.call(CIRCUIT_BREAKER) {
            val balance = client.findByPaymentKey(request.pgPaymentKey).balanceAmount
            if (balance == null) PgResult.Unknown("결제 조회 응답에 남은 금액이 없다") else PgResult.Success(CancelCheck.Remaining(balance))
        }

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
