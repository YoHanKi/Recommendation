package com.whik.infrastructure.payment.easypay

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude

// 이지페이(KICC) 온라인 결제 API 요청·응답. infrastructure 밖으로 내보내지 않는다.
// shopTransactionId가 요청 단위 멱등 키다 (당일 자정까지 유효, 재사용하면 중복 오류).

/** 결제창(등록창) 요청 */
data class EasyPayWebpayRequest(
    val mallId: String,
    val payMethodTypeCode: String,
    val currency: String,
    val amount: Long,
    val clientTypeCode: String,
    val returnUrl: String,
    val shopOrderNo: String,
    val deviceTypeCode: String,
    val orderInfo: EasyPayOrderInfo,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EasyPayWebpayResponse(
    val resCd: String,
    val resMsg: String?,
    val authPageUrl: String?,
)

data class EasyPayBillingKeyIssueRequest(
    val mallId: String,
    val shopTransactionId: String,
    val authorizationId: String,
    val shopOrderNo: String,
    val approvalReqDate: String,
) {
    override fun toString(): String = "EasyPayBillingKeyIssueRequest(shopTransactionId=$shopTransactionId, authorizationId=****)"
}

data class EasyPayBatchApprovalRequest(
    val mallId: String,
    val shopTransactionId: String,
    val shopOrderNo: String,
    val approvalReqDate: String,
    val amount: Long,
    val currency: String,
    val orderInfo: EasyPayOrderInfo,
    val payMethodInfo: EasyPayPayMethodInfo,
) {
    override fun toString(): String = "EasyPayBatchApprovalRequest(shopTransactionId=$shopTransactionId, shopOrderNo=$shopOrderNo, amount=$amount)"
}

data class EasyPayOrderInfo(
    val goodsName: String,
)

data class EasyPayPayMethodInfo(
    val billKeyMethodInfo: EasyPayBillKeyMethodInfo,
    val cardMethodInfo: EasyPayCardMethodInfo,
)

data class EasyPayBillKeyMethodInfo(
    val batchKey: String,
)

data class EasyPayCardMethodInfo(
    val installmentMonth: Int,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class EasyPayReviseRequest(
    val mallId: String,
    val shopTransactionId: String,
    val pgCno: String,
    val reviseTypeCode: String,
    val cancelReqDate: String,
    val msgAuthValue: String,
    val amount: Long?,
    val reviseMessage: String?,
)

data class EasyPayRetrieveRequest(
    val mallId: String,
    val shopTransactionId: String,
    val transactionDate: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class EasyPayApprovalResponse(
    val resCd: String,
    val resMsg: String?,
    val shopTransactionId: String?,
    val pgCno: String?,
    val amount: Long?,
    val transactionDate: String?,
    val statusCode: String?,
    val msgAuthValue: String?,
    val paymentInfo: EasyPayPaymentInfo?,
) {
    override fun toString(): String = "EasyPayApprovalResponse(resCd=$resCd, pgCno=$pgCno, amount=$amount)"
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class EasyPayPaymentInfo(
    val cardInfo: EasyPayCardInfo?,
)

/** 빌링키 발급 응답에서는 cardNo가 빌링키(batchKey)다. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class EasyPayCardInfo(
    val cardNo: String?,
) {
    override fun toString(): String = "EasyPayCardInfo(cardNo=****)"
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class EasyPayReviseResponse(
    val resCd: String,
    val resMsg: String?,
    val cancelPgCno: String?,
    val cancelAmount: Long?,
    val remainAmount: Long?,
)
