package com.whik.presentation.penalty

import com.whik.application.penalty.PenaltyCommand
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

/** 패널티 API 요청 */
class PenaltyRequest private constructor() {
    /**
     * @property type PARKING_VIOLATION, TOWED, NO_RIDING_ZONE, OTHER
     * @property feeAmount 청구할 금액 (견인비 등). 청구는 결제 작업 때 연결한다
     * @property note 관리자 메모 (이용자 개인정보를 적지 않는다)
     */
    data class Issue(
        @field:NotNull val rentalId: Long?,
        @field:NotBlank val type: String,
        @field:PositiveOrZero val feeAmount: Long = 0,
        @field:Size(max = 200) val note: String? = null,
    ) {
        fun toCommand(): PenaltyCommand.Issue = PenaltyCommand.Issue(rentalId!!, type, feeAmount, note)
    }

    data class Suspend(
        @field:NotNull @field:Positive @field:Max(365) val days: Long?,
    )
}
