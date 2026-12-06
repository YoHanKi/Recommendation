package com.whik.infrastructure.payment.easypay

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
import com.whik.support.crypto.HmacSha256
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Component
class EasyPayGateway(
    private val client: EasyPayClient,
    private val properties: EasyPayProperties,
    private val guard: PgCallGuard,
) : PaymentGateway {
    override val provider = PgProvider.EASYPAY

    /**
     * 빌키 발급용 결제창을 요청해 등록창 주소를 받는다 (결제수단 81: 빌키 발급, 금액 0).
     * TODO: 요청 필드 구성은 KICC 문서 기준이며 테스트 MID로 실제 호출해 확인해야 한다 (미검증)
     */
    override fun startBillingKeyRegistration(request: RegistrationStartRequest): PgResult<RegistrationStart> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.registerWebpay(
                    EasyPayWebpayRequest(
                        mallId = properties.mallId,
                        payMethodTypeCode = PAY_METHOD_BILLING_KEY,
                        currency = CURRENCY_KRW,
                        amount = 0,
                        clientTypeCode = CLIENT_TYPE_STANDARD,
                        returnUrl = properties.returnUrl,
                        shopOrderNo = request.orderId,
                        deviceTypeCode = DEVICE_MOBILE,
                        orderInfo = EasyPayOrderInfo(REGISTRATION_GOODS_NAME),
                    ),
                )
            val url = response.authPageUrl
            when {
                response.resCd != SUCCESS -> PgResult.Declined(response.resCd, response.resMsg.orEmpty())
                url.isNullOrBlank() -> PgResult.Unknown("등록창 응답에 주소가 없다")
                else -> PgResult.Success(RegistrationStart(customerKey = null, authPageUrl = url))
            }
        }

    override fun issueBillingKey(request: BillingKeyIssueRequest): PgResult<IssuedBillingKey> {
        val orderNo = requireNotNull(request.orderId) { "이지페이 빌링키 발급에는 등록 주문 번호가 필요하다" }
        return guard.call(CIRCUIT_BREAKER) {
            val response =
                client.issueBillingKey(
                    EasyPayBillingKeyIssueRequest(
                        mallId = properties.mallId,
                        shopTransactionId = request.idempotencyKey,
                        authorizationId = request.authToken,
                        shopOrderNo = orderNo,
                        approvalReqDate = yyyyMMdd(request.requestedAt),
                    ),
                )
            // TODO: 발급 응답의 msgAuthValue 평문 구성(amount 포함 여부)을 실제 응답으로 확인한 뒤 검증을 추가한다
            val batchKey = response.paymentInfo?.cardInfo?.cardNo
            when {
                response.resCd != SUCCESS -> PgResult.Declined(response.resCd, response.resMsg.orEmpty())
                batchKey.isNullOrBlank() -> PgResult.Unknown("발급 성공 응답에 빌링키가 없다")
                else -> PgResult.Success(IssuedBillingKey(BillingKey(batchKey), null, null))
            }
        }
    }

    override fun approve(request: ApprovalRequest): PgResult<Approval> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.approveBatch(
                    EasyPayBatchApprovalRequest(
                        mallId = properties.mallId,
                        shopTransactionId = request.idempotencyKey,
                        shopOrderNo = request.orderId,
                        approvalReqDate = yyyyMMdd(request.requestedAt),
                        amount = request.amount,
                        currency = CURRENCY_KRW,
                        orderInfo = EasyPayOrderInfo(request.orderName),
                        payMethodInfo =
                            EasyPayPayMethodInfo(
                                EasyPayBillKeyMethodInfo(request.billingKey.value),
                                EasyPayCardMethodInfo(installmentMonth = 0),
                            ),
                    ),
                )
            toApproval(response, verifyMessage = true)
        }

    override fun cancel(request: CancelRequest): PgResult<Cancellation> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.revise(
                    EasyPayReviseRequest(
                        mallId = properties.mallId,
                        shopTransactionId = request.idempotencyKey,
                        pgCno = request.pgPaymentKey,
                        reviseTypeCode = if (request.amount == null) REVISE_FULL_CANCEL else REVISE_PARTIAL_CANCEL_CARD,
                        cancelReqDate = yyyyMMdd(request.requestedAt),
                        msgAuthValue = HmacSha256.hex(properties.secretKey, "${request.pgPaymentKey}|${request.idempotencyKey}"),
                        amount = request.amount,
                        reviseMessage = request.reason,
                    ),
                )
            if (response.resCd == SUCCESS) {
                PgResult.Success(Cancellation(response.cancelAmount ?: request.amount ?: 0, response.remainAmount))
            } else {
                PgResult.Declined(response.resCd, response.resMsg.orEmpty())
            }
        }

    /** 조회 응답에는 msgAuthValue가 없다 (KICC 문서). 어제·오늘 요청만 조회할 수 있다. */
    override fun inquire(request: InquiryRequest): PgResult<Approval> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.retrieveTransaction(
                    EasyPayRetrieveRequest(
                        mallId = properties.mallId,
                        shopTransactionId = request.idempotencyKey,
                        transactionDate = yyyyMMdd(request.originalRequestedAt),
                    ),
                )
            toApproval(response, verifyMessage = false)
        }

    /**
     * 결과를 모르는 취소: 그 취소 요청의 shopTransactionId와 요청 날짜로 거래 상태를 조회한다 (어제·오늘 요청만).
     *
     * - 거래 상태 조회는 응답을 못 받은 승인·취소 요청 모두가 대상이고, 응답은 원래 요청(취소)의 응답 형식을 따른다. msgAuthValue는 없다.
     *   https://docs.kicc.co.kr/en/docs/online-payment/management/query-status
     * - 취소 응답의 cancelPgCno(취소 거래 번호)·cancelAmount가 있으면 이 취소가 처리된 것이다.
     *   https://docs.kicc.co.kr/en/docs/online-payment/management/cancel
     * - "그런 거래 없음"을 뜻하는 resCd는 문서에서 찾지 못했다. 그래서 실패 응답을 "취소되지 않음"의 증거로 쓰지 않고 Unknown으로 둔다
     *   (취소되지 않은 건은 확정하지 못하고 수동 확인으로 간다). TODO: 테스트 MID로 응답 형식과 없는 거래의 resCd 확인 (미검증)
     */
    override fun inquireCancel(request: CancelInquiryRequest): PgResult<CancelCheck> =
        guard.call(CIRCUIT_BREAKER) {
            val response =
                client.retrieveCancelTransaction(
                    EasyPayRetrieveRequest(
                        mallId = properties.mallId,
                        shopTransactionId = request.idempotencyKey,
                        transactionDate = yyyyMMdd(request.originalRequestedAt),
                    ),
                )
            val canceledAmount = response.cancelAmount
            if (response.resCd == SUCCESS && !response.cancelPgCno.isNullOrBlank() && canceledAmount != null) {
                PgResult.Success(CancelCheck.Applied(canceledAmount))
            } else {
                PgResult.Unknown("취소 거래를 확인하지 못했다 resCd=${response.resCd}")
            }
        }

    private fun toApproval(
        response: EasyPayApprovalResponse,
        verifyMessage: Boolean,
    ): PgResult<Approval> {
        if (response.resCd != SUCCESS) return PgResult.Declined(response.resCd, response.resMsg.orEmpty())
        val pgCno = response.pgCno ?: return PgResult.Unknown("승인 응답에 거래 번호(pgCno)가 없다")
        val amount = response.amount ?: return PgResult.Unknown("승인 응답에 금액이 없다")
        if (verifyMessage && !isAuthentic(pgCno, amount, response)) {
            // 승인됐을 수 있지만 응답을 믿을 수 없다. 조회로 상태를 맞춘다.
            return PgResult.Unknown("응답 메시지 인증 실패")
        }
        return PgResult.Success(Approval(pgCno, amount))
    }

    /** msgAuthValue = HMAC-SHA256(pgCno|amount|transactionDate, 시크릿 키) */
    private fun isAuthentic(
        pgCno: String,
        amount: Long,
        response: EasyPayApprovalResponse,
    ): Boolean {
        val expected = HmacSha256.hex(properties.secretKey, "$pgCno|$amount|${response.transactionDate.orEmpty()}")
        return HmacSha256.matches(expected, response.msgAuthValue)
    }

    private fun yyyyMMdd(at: Instant): String = DATE.format(at.atZone(SEOUL))

    companion object {
        const val CIRCUIT_BREAKER = "easypay"
        private const val SUCCESS = "0000"
        private const val CURRENCY_KRW = "00"
        private const val PAY_METHOD_BILLING_KEY = "81"
        private const val CLIENT_TYPE_STANDARD = "00"
        private const val DEVICE_MOBILE = "mobile"
        private const val REGISTRATION_GOODS_NAME = "휙 결제수단 등록"
        private const val REVISE_FULL_CANCEL = "40"
        private const val REVISE_PARTIAL_CANCEL_CARD = "32"
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    }
}
