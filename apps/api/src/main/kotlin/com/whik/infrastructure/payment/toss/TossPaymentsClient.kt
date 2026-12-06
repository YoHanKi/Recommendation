package com.whik.infrastructure.payment.toss

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader

/**
 * 토스페이먼츠 API. POST 요청에는 모두 Idempotency-Key를 붙인다
 * (키 + API 키 + URL + 메서드가 같으면 같은 요청으로 본다).
 */
@FeignClient(
    name = TossPaymentsClient.NAME,
    url = "\${whik.pg.toss.base-url}",
    configuration = [TossPaymentsFeignConfig::class],
)
interface TossPaymentsClient {
    @PostMapping("/v1/billing/authorizations/issue", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun issueBillingKey(
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody body: TossBillingKeyIssueRequest,
    ): TossBillingResponse

    @PostMapping("/v1/billing/{billingKey}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun approveBilling(
        @PathVariable billingKey: String,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody body: TossBillingApproveRequest,
    ): TossPaymentResponse

    @PostMapping("/v1/payments/{paymentKey}/cancel", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun cancel(
        @PathVariable paymentKey: String,
        @RequestHeader("Idempotency-Key") idempotencyKey: String,
        @RequestBody body: TossCancelRequest,
    ): TossPaymentResponse

    @GetMapping("/v1/payments/orders/{orderId}")
    fun findByOrderId(
        @PathVariable orderId: String,
    ): TossPaymentResponse

    @GetMapping("/v1/payments/{paymentKey}")
    fun findByPaymentKey(
        @PathVariable paymentKey: String,
    ): TossPaymentResponse

    companion object {
        const val NAME = "toss-payments"
    }
}
