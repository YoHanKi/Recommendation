package com.whik.infrastructure.device

import com.whik.domain.common.GeoBounds
import com.whik.domain.device.Device
import com.whik.domain.device.DeviceStatus
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface DeviceJpaRepository : JpaRepository<Device, Long> {
    fun existsBySerialNumber(serialNumber: String): Boolean

    @Query(
        """
        select d.id from Device d
        where d.status in :attentionStatuses
           or coalesce(d.lastReportedAt, d.registeredAt) <= :noSignalBefore
           or (d.status = :available and d.idleSince <= :idleBefore)
        order by d.id
        """,
    )
    fun findTaskCandidateIds(
        attentionStatuses: Collection<DeviceStatus>,
        available: DeviceStatus,
        noSignalBefore: Instant,
        idleBefore: Instant,
        pageable: Pageable,
    ): List<Long>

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
