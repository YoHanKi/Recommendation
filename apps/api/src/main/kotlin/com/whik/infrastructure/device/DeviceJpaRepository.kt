package com.whik.infrastructure.device

import com.whik.domain.common.GeoBounds
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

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
