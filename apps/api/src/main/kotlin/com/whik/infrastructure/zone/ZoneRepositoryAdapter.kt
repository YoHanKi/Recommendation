package com.whik.infrastructure.zone

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import com.whik.domain.zone.Zone
import com.whik.domain.zone.ZoneRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository

@Repository
class ZoneRepositoryAdapter(
    private val jpa: ZoneJpaRepository,
) : ZoneRepository {
    override fun save(zone: Zone): Zone = jpa.save(zone)

    override fun findById(id: Long): Zone? = jpa.findById(id).orElse(null)

    override fun findActiveCandidates(point: GeoPoint): List<Zone> = jpa.findActiveCandidates(point.latitude, point.longitude)

    override fun findActiveIntersecting(bounds: GeoBounds): List<Zone> =
        jpa.findActiveIntersecting(bounds.minLatitude, bounds.maxLatitude, bounds.minLongitude, bounds.maxLongitude, PageRequest.of(0, MAX_ZONES))

    companion object {
        /** 화면 한 번에 돌려줄 최대 구역 수 */
        const val MAX_ZONES = 500
    }
}
