package com.whik.infrastructure.payment.easypay

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

@FeignClient(
    name = EasyPayClient.NAME,
    url = "\${whik.pg.easypay.base-url}",
    configuration = [EasyPayFeignConfig::class],
)
interface EasyPayClient {
    @PostMapping("/api/ep9/trades/webpay", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun registerWebpay(
        @RequestBody body: EasyPayWebpayRequest,
    ): EasyPayWebpayResponse

    @PostMapping("/api/ep9/trades/approval", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun issueBillingKey(
        @RequestBody body: EasyPayBillingKeyIssueRequest,
    ): EasyPayApprovalResponse

    @PostMapping("/api/trades/approval/batch", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun approveBatch(
        @RequestBody body: EasyPayBatchApprovalRequest,
    ): EasyPayApprovalResponse

    @PostMapping("/api/trades/revise", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun revise(
        @RequestBody body: EasyPayReviseRequest,
    ): EasyPayReviseResponse

    @PostMapping("/api/trades/retrieveTransaction", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun retrieveTransaction(
        @RequestBody body: EasyPayRetrieveRequest,
    ): EasyPayApprovalResponse

    companion object {
        const val NAME = "easypay"
    }
}
