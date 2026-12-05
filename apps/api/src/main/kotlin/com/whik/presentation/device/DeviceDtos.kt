package com.whik.presentation.device

import com.whik.application.device.DeviceResult
import com.whik.application.device.LocationReportCommand
import com.whik.application.device.NearbyDeviceResult
import com.whik.application.device.RegisterDeviceCommand
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class RegisterDeviceRequest(
    @field:NotBlank @field:Size(max = 40) val serialNumber: String,
    @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
    @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
    @field:NotNull @field:Min(0) @field:Max(100) val batteryLevel: Int?,
) {
    fun toCommand(): RegisterDeviceCommand = RegisterDeviceCommand(serialNumber, latitude!!, longitude!!, batteryLevel!!)
}

data class LocationReportRequest(
    @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
    @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
    @field:NotNull @field:Min(0) @field:Max(100) val batteryLevel: Int?,
    @field:NotNull val reportedAt: Instant?,
) {
    fun toCommand(): LocationReportCommand = LocationReportCommand(latitude!!, longitude!!, batteryLevel!!, reportedAt!!)
}

data class DeviceResponse(
    val deviceId: Long,
    val serialNumber: String,
    val status: String,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
) {
    companion object {
        fun from(r: DeviceResult): DeviceResponse = DeviceResponse(r.deviceId, r.serialNumber, r.status, r.latitude, r.longitude, r.batteryLevel)
    }
}

data class NearbyDeviceResponse(
    val deviceId: Long,
    val serialNumber: String,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
    val distanceMeters: Int,
) {
    companion object {
        fun from(r: NearbyDeviceResult): NearbyDeviceResponse =
            NearbyDeviceResponse(r.deviceId, r.serialNumber, r.latitude, r.longitude, r.batteryLevel, r.distanceMeters)
    }
}
