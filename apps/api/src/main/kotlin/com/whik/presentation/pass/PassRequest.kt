package com.whik.presentation.pass

import com.whik.application.pass.PassCommand
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

/** 이용권 API 요청 */
class PassRequest private constructor() {
    /**
     * @property freeUnlock 이용권 기간 동안 잠금 해제 무료
     * @property dailyFreeMinutes 하루(서비스 시간대) 무료 주행 분
     * @property price 판매가 (구매는 결제 작업 때)
     */
    data class CreateProduct(
        @field:NotBlank @field:Size(max = 100) val name: String,
        @field:NotNull @field:Positive val durationDays: Int?,
        val freeUnlock: Boolean = false,
        @field:PositiveOrZero val dailyFreeMinutes: Int = 0,
        @field:PositiveOrZero val price: Long = 0,
    ) {
        fun toCommand(): PassCommand.CreateProduct = PassCommand.CreateProduct(name, durationDays!!, freeUnlock, dailyFreeMinutes, price)
    }

    data class Grant(
        @field:NotNull val productId: Long?,
    )
}
