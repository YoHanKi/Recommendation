package com.whik.domain.device

import com.whik.domain.common.GeoPoint

interface DeviceRepository {
    fun save(device: Device): Device

    fun findById(id: Long): Device?

    fun existsBySerialNumber(serialNumber: String): Boolean

    /** 반경 안의 대여 가능 기기를 가까운 순으로 최대 [limit]대 */
    fun findRentableNear(
        center: GeoPoint,
        radiusMeters: Int,
        limit: Int,
    ): List<Device>
}
