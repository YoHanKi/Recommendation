package com.whik.infrastructure.payment.toss

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude

// 토스페이먼츠 API 요청·응답. infrastructure 밖으로 내보내지 않는다.

data class TossBillingKeyIssueRequest(
    val authKey: String,
    val customerKey: String,
) {
    override fun toString(): String = "TossBillingKeyIssueRequest(authKey=****, customerKey=$customerKey)"
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class TossBillingResponse(
    val billingKey: String,
    val customerKey: String?,
    val cardCompany: String?,
    val cardNumber: String?,
) {
    override fun toString(): String = "TossBillingResponse(billingKey=****, cardCompany=$cardCompany)"
}

data class TossBillingApproveRequest(
    val customerKey: String,
    val amount: Long,
    val orderId: String,
    val orderName: String,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class TossCancelRequest(
    val cancelReason: String,
    val cancelAmount: Long?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class TossPaymentResponse(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val totalAmount: Long,
    val balanceAmount: Long?,
    val cancels: List<TossCancel>?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class TossCancel(
    val cancelAmount: Long,
    val transactionKey: String?,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class TossErrorResponse(
    val code: String?,
    val message: String?,
)
