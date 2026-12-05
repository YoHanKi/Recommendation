package com.whik.domain.zone

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint

interface ZoneRepository {
    fun save(zone: Zone): Zone

    fun findById(id: Long): Zone?

    /** bbox에 점이 들어가는 활성 구역 (다각형 포함 여부는 아직 모른다. 정밀 판정은 [Zone.contains]) */
    fun findActiveCandidates(point: GeoPoint): List<Zone>

    /** bbox가 [bounds]와 겹치는 활성 구역 (지도 화면 표시용) */
    fun findActiveIntersecting(bounds: GeoBounds): List<Zone>
}
