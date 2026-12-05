package com.whik.presentation.rental

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 예약 API 문서. 구현은 [ReservationController] */
@Tag(name = "예약", description = "기기를 10분 무료로 잡아 둔다. 예약한 기기는 대여 API로 빌린다")
interface ReservationApiSpec {
    @Operation(
        summary = "기기 예약",
        description = "대여 자격이 있어야 예약할 수 있다. 회원당 하나, 10분이 지나면 풀린다. 예약 중에 다른 기기를 빌리려면 예약을 먼저 취소한다.",
    )
    @ApiResponse(responseCode = "201", description = "예약됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "403", description = "대여 자격 오류 (대여 API와 같다)")
    @ApiResponse(responseCode = "404", description = "DEVICE_NOT_FOUND")
    @ApiResponse(responseCode = "409", description = "DEVICE_NOT_RENTABLE, RESERVATION_EXISTS, ACTIVE_RENTAL_EXISTS")
    fun reserve(
        memberId: Long,
        request: RentalRequest.Reserve,
    ): RentalResponse.Reservation

    @Operation(summary = "예약 취소")
    @ApiResponse(responseCode = "204", description = "취소됨")
    @ApiResponse(responseCode = "401", description = "MEMBER_ID_HEADER_MISSING")
    @ApiResponse(responseCode = "404", description = "RESERVATION_NOT_FOUND: 없거나, 남의 것이거나, 끝난 예약")
    fun cancel(
        memberId: Long,
        reservationId: Long,
    )
}
