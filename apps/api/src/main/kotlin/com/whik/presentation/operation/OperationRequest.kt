package com.whik.presentation.operation

import com.whik.application.operation.OperationCommand
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

/** 운영 API 요청 */
class OperationRequest private constructor() {
    /** @property category BRAKE, TIRE, BATTERY, LOCK, THROTTLE, OTHER */
    data class ReportFault(
        @field:NotBlank val category: String,
        @field:Size(max = 500) val description: String? = null,
    ) {
        fun toCommand(): OperationCommand.ReportFault = OperationCommand.ReportFault(category, description)

        override fun toString(): String = "OperationRequest.ReportFault(category=$category, description=****)"
    }

    /** 운영자 작업 목록 (?lat=&lng=). 위치를 주면 같은 우선순위 안에서 가까운 순 */
    data class TaskQuery(
        @field:DecimalMin("-90") @field:DecimalMax("90") val lat: Double? = null,
        @field:DecimalMin("-180") @field:DecimalMax("180") val lng: Double? = null,
    )

    /** @property operatorId 운영자 (운영자 계정·인증은 아직 없다) */
    data class Assign(
        @field:NotNull @field:Positive val operatorId: Long?,
    )

    /** @property latitude, longitude 재배치 작업에서 기기를 옮긴 위치 (재배치에만 필수) */
    data class Complete(
        @field:NotNull @field:Positive val operatorId: Long?,
        @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double? = null,
        @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double? = null,
    ) {
        fun toCommand(): OperationCommand.CompleteTask = OperationCommand.CompleteTask(operatorId!!, latitude, longitude)
    }
}
