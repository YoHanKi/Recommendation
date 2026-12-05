package com.whik.infrastructure.device

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceRepository
import com.whik.domain.device.DeviceStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository

interface DeviceJpaRepository : JpaRepository<Device, Long> {
    fun existsBySerialNumber(serialNumber: String): Boolean

    /** (latitude, longitude) B-tree 인덱스로 사각형 안의 후보를 고른다. */
    @Query(
        """
        select d from Device d
        where d.status = :status
          and d.position.latitude between :#{#bounds.minLatitude} and :#{#bounds.maxLatitude}
          and d.position.longitude between :#{#bounds.minLongitude} and :#{#bounds.maxLongitude}
        """,
    )
    fun findInBounds(
        status: DeviceStatus,
        bounds: GeoBounds,
    ): List<Device>
}

@Repository
class DeviceRepositoryAdapter(
    private val jpa: DeviceJpaRepository,
) : DeviceRepository {
    override fun save(device: Device): Device = jpa.save(device)

    override fun findById(id: Long): Device? = jpa.findById(id).orElse(null)

    override fun existsBySerialNumber(serialNumber: String): Boolean = jpa.existsBySerialNumber(serialNumber)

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
