package com.whik.presentation.payment

import com.whik.application.payment.PaymentCancelService
import com.whik.application.payment.PaymentService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/payments")
class PaymentController(
    private val paymentService: PaymentService,
    private val paymentCancelService: PaymentCancelService,
) : PaymentApiSpec {
    @PostMapping("/{paymentId}/retry")
    override fun retry(
        @CurrentMemberId memberId: Long,
        @PathVariable paymentId: Long,
    ): PaymentResponse.Detail = PaymentResponse.Detail.from(paymentService.retry(memberId, paymentId))

    @PostMapping("/{paymentId}/cancel")
    override fun cancel(
        @PathVariable paymentId: Long,
        @Valid @RequestBody request: PaymentRequest.Cancel,
    ): PaymentResponse.Detail = PaymentResponse.Detail.from(paymentCancelService.cancel(paymentId, request.amount, request.reason))
}
