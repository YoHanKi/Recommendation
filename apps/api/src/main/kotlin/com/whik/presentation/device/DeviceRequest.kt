package com.whik.presentation.device

import com.whik.application.device.DeviceCommand
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

/** 기기 API 요청 */
class DeviceRequest private constructor() {
    data class Register(
        @field:NotBlank @field:Size(max = 40) val serialNumber: String,
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
        @field:NotNull @field:Min(0) @field:Max(100) val batteryLevel: Int?,
    ) {
        fun toCommand(): DeviceCommand.Register = DeviceCommand.Register(serialNumber, latitude!!, longitude!!, batteryLevel!!)
    }

    /** 주변 기기 조회 쿼리 파라미터 (?lat=&lng=&radius=) */
    data class Nearby(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val lat: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val lng: Double?,
        @field:Min(1) @field:Max(MAX_RADIUS_METERS) val radius: Int = DEFAULT_RADIUS_METERS,
    ) {
        companion object {
            const val DEFAULT_RADIUS_METERS = 500
            const val MAX_RADIUS_METERS = 2000L
        }
    }

    /** 기기 명령 응답. success=false면 기기가 실행에 실패했다 */
    data class Ack(
        @field:NotNull val success: Boolean?,
    )

    data class ReportLocation(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
        @field:NotNull @field:Min(0) @field:Max(100) val batteryLevel: Int?,
        @field:NotNull val reportedAt: Instant?,
    ) {
        fun toCommand(): DeviceCommand.ReportLocation = DeviceCommand.ReportLocation(latitude!!, longitude!!, batteryLevel!!, reportedAt!!)
    }
}
