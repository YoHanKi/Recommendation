package com.whik.presentation.rental

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull

/** 대여 API 요청 */
class RentalRequest private constructor() {
    /** @property couponId 이 대여에 쓸 쿠폰 (선택). 반납 때 할인된다 */
    data class Rent(
        @field:NotNull val deviceId: Long?,
        val couponId: Long? = null,
    )

    /** 반납 위치는 앱이 기기 옆에서 보낸다. 기기 보고 위치와 대조하는 일은 지오펜스 기능(MVP 이후)에서 한다. */
    data class Return(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
    )
}
