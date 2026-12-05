package com.whik.presentation.payment

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 결제 API 문서. 구현은 [PaymentController] */
@Tag(name = "결제", description = "미납 재결제(이용자), 결제 취소(관리자). 반납 후 결제는 서버가 자동으로 한다")
interface PaymentApiSpec {
    @Operation(
        summary = "미납 재결제",
        description = "실패(FAILED)한 결제를 지금 등록된 카드로 새 주문 번호를 써서 다시 승인한다. 승인되면 대여가 PAID가 된다.",
    )
    @ApiResponse(responseCode = "200", description = "승인됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "403", description = "PAYMENT_METHOD_REQUIRED: 쓸 카드가 없다")
    @ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND: 없거나 남의 결제")
    @ApiResponse(responseCode = "409", description = "PAYMENT_NOT_RETRYABLE: 실패 상태가 아니다")
    @ApiResponse(responseCode = "422", description = "PG_DECLINED: 다시 거절됨 (미납 유지)")
    @ApiResponse(responseCode = "503", description = "PG_UNAVAILABLE, PG_RESULT_UNKNOWN (결과는 서버가 조회로 확정한다)")
    fun retry(
        memberId: Long,
        paymentId: Long,
    ): PaymentResponse.Detail

    @Operation(
        summary = "결제 취소 (관리자)",
        description = "전액 또는 부분 취소. amount가 없으면 남은 금액 전부. 취소할 금액은 남은 결제 금액을 넘을 수 없다.",
    )
    @ApiResponse(responseCode = "200", description = "취소됨 (PARTIAL_CANCELED 또는 CANCELED)")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST, CANCEL_AMOUNT_EXCEEDED")
    @ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "PAYMENT_NOT_CANCELABLE: 승인된 결제가 아니다")
    @ApiResponse(responseCode = "422", description = "PG_DECLINED: PG가 거절함 (잔액 변화 없음)")
    @ApiResponse(responseCode = "503", description = "PG_UNAVAILABLE, PG_RESULT_UNKNOWN (결과 모름이면 취소 금액이 잔액에서 예약된 채로 남는다)")
    fun cancel(
        paymentId: Long,
        request: PaymentRequest.Cancel,
    ): PaymentResponse.Detail
}
