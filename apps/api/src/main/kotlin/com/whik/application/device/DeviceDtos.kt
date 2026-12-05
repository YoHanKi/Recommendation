package com.whik.application.device

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import java.time.Instant
import kotlin.math.roundToInt

data class RegisterDeviceCommand(
    val serialNumber: String,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
)

data class LocationReportCommand(
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
    val reportedAt: Instant,
)

data class DeviceResult(
    val deviceId: Long,
    val serialNumber: String,
    val status: String,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
) {
    companion object {
        fun from(device: Device): DeviceResult =
            DeviceResult(
                device.id,
                device.serialNumber,
                device.status.name,
                device.position.latitude,
                device.position.longitude,
                device.batteryLevel,
            )
    }
}

data class NearbyDeviceResult(
    val deviceId: Long,
    val serialNumber: String,
    val latitude: Double,
    val longitude: Double,
    val batteryLevel: Int,
    val distanceMeters: Int,
) {
    companion object {
        fun of(
            device: Device,
            center: GeoPoint,
        ): NearbyDeviceResult =
            NearbyDeviceResult(
                device.id,
                device.serialNumber,
                device.position.latitude,
                device.position.longitude,
                device.batteryLevel,
                device.position.distanceMetersTo(center).roundToInt(),
            )
    }
}
