package com.whik.domain.device

import com.whik.domain.common.GeoPoint
import java.time.Instant

interface DeviceRepository {
    fun save(device: Device): Device

    fun findById(id: Long): Device?

    fun existsBySerialNumber(serialNumber: String): Boolean

    /** 운영 작업 규칙에 걸릴 수 있는 기기: 배터리 부족·대여 중지, [noSignalBefore] 이전 마지막 보고, [idleBefore] 이전부터 대기 */
    fun findTaskCandidateIds(
        noSignalBefore: Instant,
        idleBefore: Instant,
        limit: Int,
    ): List<Long>

    /** 반경 안의 대여 가능 기기를 가까운 순으로 최대 [limit]대 */
    fun findRentableNear(
        center: GeoPoint,
        radiusMeters: Int,
        limit: Int,
    ): List<Device>
}
