package com.whik.presentation.payment

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

/** 결제 API 요청 */
class PaymentRequest private constructor() {
    /** @property amount 없으면 남은 금액 전부 */
    data class Cancel(
        @field:Positive val amount: Long?,
        @field:NotBlank @field:Size(max = 200) val reason: String,
    )
}
