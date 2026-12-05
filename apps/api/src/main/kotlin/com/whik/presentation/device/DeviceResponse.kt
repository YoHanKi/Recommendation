package com.whik.presentation.device

import com.whik.application.device.DeviceResult

/** 기기 API 응답 */
class DeviceResponse private constructor() {
    data class Detail(
        val deviceId: Long,
        val serialNumber: String,
        val status: String,
        val latitude: Double,
        val longitude: Double,
        val batteryLevel: Int,
    ) {
        companion object {
            fun from(r: DeviceResult.Detail): Detail = Detail(r.deviceId, r.serialNumber, r.status, r.latitude, r.longitude, r.batteryLevel)
        }
    }

    data class Nearby(
        val deviceId: Long,
        val serialNumber: String,
        val latitude: Double,
        val longitude: Double,
        val batteryLevel: Int,
        val distanceMeters: Int,
    ) {
        companion object {
            fun from(r: DeviceResult.Nearby): Nearby = Nearby(r.deviceId, r.serialNumber, r.latitude, r.longitude, r.batteryLevel, r.distanceMeters)
        }
    }
}
