package com.whik.presentation.rental

import com.whik.application.rental.RentalCommand
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size

/** 대여 API 요청 */
class RentalRequest private constructor() {
    /** @property couponId 이 대여에 쓸 쿠폰 (선택). 반납 때 할인된다 */
    data class Rent(
        @field:NotNull val deviceId: Long?,
        val couponId: Long? = null,
    )

    /**
     * @property category BRAKE, TIRE, BATTERY, LOCK, THROTTLE, OTHER
     * @property description 자유 입력 (선택, 500자). 개인정보를 적지 않도록 안내한다
     */
    data class ReportFault(
        @field:NotBlank val category: String,
        @field:Size(max = 500) val description: String? = null,
    ) {
        fun toCommand(): RentalCommand.ReportFault = RentalCommand.ReportFault(category, description)

        override fun toString(): String = "RentalRequest.ReportFault(category=$category, description=****)"
    }

    data class Reserve(
        @field:NotNull val deviceId: Long?,
    )

    /** 반납 위치는 앱이 기기 옆에서 보낸다. 기기 보고 위치와 대조하는 일은 지오펜스 기능(MVP 이후)에서 한다. */
    data class Return(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
    )
}
