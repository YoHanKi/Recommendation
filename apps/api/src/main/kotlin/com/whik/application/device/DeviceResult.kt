package com.whik.application.device

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import kotlin.math.roundToInt

/** 기기 유스케이스 출력 */
class DeviceResult private constructor() {
    data class Detail(
        val deviceId: Long,
        val serialNumber: String,
        val status: String,
        val latitude: Double,
        val longitude: Double,
        val batteryLevel: Int,
    ) {
        companion object {
            fun from(device: Device): Detail =
                Detail(
                    device.id,
                    device.serialNumber,
                    device.status.name,
                    device.position.latitude,
                    device.position.longitude,
                    device.batteryLevel,
                )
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
            fun of(
                device: Device,
                center: GeoPoint,
            ): Nearby =
                Nearby(
                    device.id,
                    device.serialNumber,
                    device.position.latitude,
                    device.position.longitude,
                    device.batteryLevel,
                    device.position.distanceMetersTo(center).roundToInt(),
                )
        }
    }
}
