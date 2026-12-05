package com.whik.application.zone

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import com.whik.domain.zone.GeoPolygon
import com.whik.domain.zone.ReturnZonePolicy
import com.whik.domain.zone.Zone
import com.whik.domain.zone.ZoneRepository
import com.whik.domain.zone.ZoneType
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ZoneService(
    private val zoneRepository: ZoneRepository,
    private val clock: Clock,
) {
    @Transactional
    fun register(command: ZoneCommand.Register): ZoneResult.Detail {
        val polygon = GeoPolygon(command.vertices.map { GeoPoint(it.latitude, it.longitude) })
        val zone = Zone.create(command.name, ZoneType.parse(command.type), polygon, command.speedLimitKmh, clock.instant())
        return ZoneResult.Detail.from(zoneRepository.save(zone))
    }

    @Transactional
    fun deactivate(zoneId: Long) {
        val zone = zoneRepository.findById(zoneId) ?: throw WhikException(ErrorCode.ZONE_NOT_FOUND)
        zone.deactivate(clock.instant())
    }

    /** 앱 지도 화면 안의 활성 구역 */
    @Transactional(readOnly = true)
    fun findInViewport(
        minLatitude: Double,
        maxLatitude: Double,
        minLongitude: Double,
        maxLongitude: Double,
    ): List<ZoneResult.Detail> =
        zoneRepository.findActiveIntersecting(GeoBounds.viewport(minLatitude, maxLatitude, minLongitude, maxLongitude))
            .map(ZoneResult.Detail::from)

    /** 여기서 반납할 수 있는지 미리 확인 (반납 API와 같은 규칙) */
    @Transactional(readOnly = true)
    fun checkReturn(
        latitude: Double,
        longitude: Double,
    ): ZoneResult.ReturnCheck {
        val position = GeoPoint(latitude, longitude)
        return ZoneResult.ReturnCheck.from(ReturnZonePolicy.verdict(position, zoneRepository.findActiveCandidates(position)))
    }
}
