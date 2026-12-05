package com.whik.application.device

import java.time.Instant

/** 기기 유스케이스 입력 */
class DeviceCommand private constructor() {
    data class Register(
        val serialNumber: String,
        val latitude: Double,
        val longitude: Double,
        val batteryLevel: Int,
    )

    data class ReportLocation(
        val latitude: Double,
        val longitude: Double,
        val batteryLevel: Int,
        val reportedAt: Instant,
    )
}
