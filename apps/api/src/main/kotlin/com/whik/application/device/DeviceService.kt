package com.whik.application.device

import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class DeviceService(
    private val deviceRepository: DeviceRepository,
    private val clock: Clock,
) {
    @Transactional
    fun register(command: DeviceCommand.Register): DeviceResult.Detail {
        if (deviceRepository.existsBySerialNumber(command.serialNumber)) throw WhikException(ErrorCode.DEVICE_ALREADY_REGISTERED)
        val device =
            Device.register(command.serialNumber, GeoPoint(command.latitude, command.longitude), command.batteryLevel, clock.instant())
        return DeviceResult.Detail.from(deviceRepository.save(device))
    }

    @Transactional(readOnly = true)
    fun findNearby(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
    ): List<DeviceResult.Nearby> {
        val center = GeoPoint(latitude, longitude)
        return deviceRepository.findRentableNear(center, radiusMeters, NEARBY_LIMIT).map { DeviceResult.Nearby.of(it, center) }
    }

    companion object {
        const val NEARBY_LIMIT = 50
    }
}
