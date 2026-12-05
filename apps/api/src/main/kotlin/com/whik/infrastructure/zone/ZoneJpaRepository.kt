package com.whik.infrastructure.zone

import com.whik.domain.zone.Zone
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface ZoneJpaRepository : JpaRepository<Zone, Long> {
    /** bbox에 점이 들어가는 활성 구역 */
    @Query(
        """
        select z from Zone z
        where z.active = true
          and z.minLatitude <= :lat and z.maxLatitude >= :lat
          and z.minLongitude <= :lng and z.maxLongitude >= :lng
        """,
    )
    fun findActiveCandidates(
        lat: Double,
        lng: Double,
    ): List<Zone>

    /** bbox가 화면 범위와 겹치는 활성 구역 */
    @Query(
        """
        select z from Zone z
        where z.active = true
          and z.minLatitude <= :maxLat and z.maxLatitude >= :minLat
          and z.minLongitude <= :maxLng and z.maxLongitude >= :minLng
        order by z.id
        """,
    )
    fun findActiveIntersecting(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        pageable: Pageable,
    ): List<Zone>
}
