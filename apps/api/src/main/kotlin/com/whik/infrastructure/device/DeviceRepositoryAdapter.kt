package com.whik.infrastructure.device

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceRepository
import com.whik.domain.device.DeviceStatus
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class DeviceRepositoryAdapter(
    private val jpa: DeviceJpaRepository,
) : DeviceRepository {
    override fun save(device: Device): Device = jpa.save(device)

    override fun findById(id: Long): Device? = jpa.findById(id).orElse(null)

    override fun existsBySerialNumber(serialNumber: String): Boolean = jpa.existsBySerialNumber(serialNumber)

    override fun findTaskCandidateIds(
        noSignalBefore: Instant,
        idleBefore: Instant,
        limit: Int,
    ): List<Long> =
        jpa.findTaskCandidateIds(
            listOf(DeviceStatus.LOW_BATTERY, DeviceStatus.MAINTENANCE),
            DeviceStatus.AVAILABLE,
            noSignalBefore,
            idleBefore,
            PageRequest.of(0, limit),
        )

    /** 사각형 범위로 후보를 고른 뒤, 실제 거리로 반경 밖(사각형 모서리)을 걸러내고 가까운 순으로 자른다. */
    override fun findRentableNear(
        center: GeoPoint,
        radiusMeters: Int,
        limit: Int,
    ): List<Device> =
        jpa.findInBounds(DeviceStatus.AVAILABLE, GeoBounds.around(center, radiusMeters.toDouble()))
            .map { it to it.position.distanceMetersTo(center) }
            .filter { (_, distance) -> distance <= radiusMeters }
            .sortedBy { (_, distance) -> distance }
            .take(limit)
            .map { (device, _) -> device }
}
