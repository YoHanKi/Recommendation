package com.whik.presentation.rental

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 대여 API 문서. 구현은 [RentalController] */
@Tag(name = "대여", description = "대여, 반납, 대여 내역")
interface RentalApiSpec {
    @Operation(
        summary = "대여 시작",
        description = "대여 자격(이용 가능한 회원, 만 16세 이상, 유효한 면허, 카드, 미납 없음, 진행 중 대여 없음)을 확인하고 기기를 대여한다. " +
            "그 시점의 요금 정책이 대여에 고정된다. couponId를 주면 쿠폰이 이 대여에 묶이고 반납 때 할인된다. " +
                "대여는 UNLOCKING으로 시작하고 기기가 잠금 해제를 응답하면 ACTIVE가 되어 과금이 시작된다. 15초 안에 응답이 없으면 CANCELED(요금 없음). " +
                "앱은 대여 내역 조회로 상태를 확인한다.",
    )
    @ApiResponse(responseCode = "201", description = "대여됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(
        responseCode = "403",
        description = "MEMBER_NOT_ACTIVE, UNDER_AGE, LICENSE_REQUIRED, PAYMENT_METHOD_REQUIRED, UNPAID_RENTAL_EXISTS",
    )
    @ApiResponse(responseCode = "404", description = "DEVICE_NOT_FOUND, COUPON_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "DEVICE_NOT_RENTABLE, ACTIVE_RENTAL_EXISTS, COUPON_NOT_USABLE")
    fun rent(
        memberId: Long,
        request: RentalRequest.Rent,
    ): RentalResponse.Detail

    @Operation(
        summary = "반납",
        description = "요금을 확정하고 기기를 반납 위치에 둔다. 결제는 응답 뒤에 비동기로 진행되며 결과는 대여 내역의 payment에서 확인한다. " +
            "요금: 잠금 해제 + 분 단위 올림 × 분당 요금 + 야간(22~06시) 할증.",
    )
    @ApiResponse(responseCode = "200", description = "반납됨 (status ENDED, 요금 확정)")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND: 없거나 남의 대여")
    @ApiResponse(
        responseCode = "409",
        description = "RENTAL_NOT_ACTIVE: 이미 반납함 / RETURN_OUTSIDE_SERVICE_AREA, RETURN_IN_NO_PARKING_ZONE: 반납할 수 없는 위치 (대여는 계속되고 요금도 계속 오른다)",
    )
    fun returnDevice(
        memberId: Long,
        rentalId: Long,
        request: RentalRequest.Return,
    ): RentalResponse.Detail

    @Operation(
        summary = "대여 중 고장 신고",
        description = "기기의 마지막 보고 위치에서 대여를 바로 끝낸다 (반납 구역 검사 없음). 요금은 받지 않고(요금 항목 모두 0원) 묶인 쿠폰은 돌려준다. " +
            "기기는 대여를 중지하고 수리 작업이 생긴다.",
    )
    @ApiResponse(responseCode = "200", description = "대여 종료 (endReason은 내역에 남는다)")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 알 수 없는 고장 분류")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "RENTAL_NOT_ACTIVE")
    fun reportFault(
        memberId: Long,
        rentalId: Long,
        request: RentalRequest.ReportFault,
    ): RentalResponse.Detail

    @Operation(summary = "대여 내역", description = "요금 항목과 결제 상태. 본인 것만 볼 수 있다.")
    @ApiResponse(responseCode = "200", description = "조회됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RENTAL_NOT_FOUND: 없거나 남의 대여")
    fun get(
        memberId: Long,
        rentalId: Long,
    ): RentalResponse.Detail
}
