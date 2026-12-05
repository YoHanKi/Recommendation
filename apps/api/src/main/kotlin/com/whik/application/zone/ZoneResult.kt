package com.whik.application.zone

import com.whik.domain.zone.ReturnVerdict
import com.whik.domain.zone.Zone
import com.whik.domain.zone.ZoneViolation
import java.time.Instant

/** 지오펜스 유스케이스 출력 */
class ZoneResult private constructor() {
    /** @property vertices [[위도, 경도], ...] */
    data class Detail(
        val zoneId: Long,
        val name: String,
        val type: String,
        val vertices: List<List<Double>>,
        val speedLimitKmh: Int?,
    ) {
        companion object {
            fun from(zone: Zone): Detail =
                Detail(
                    zoneId = zone.id,
                    name = zone.name,
                    type = zone.type.name,
                    vertices = zone.polygon.vertices.map { listOf(it.latitude, it.longitude) },
                    speedLimitKmh = zone.speedLimitKmh,
                )
        }
    }

    /** @property reason 반납할 수 없으면 이유 (OUTSIDE_SERVICE_AREA, IN_NO_PARKING_ZONE) */
    data class ReturnCheck(
        val returnable: Boolean,
        val reason: String?,
    ) {
        companion object {
            fun from(verdict: ReturnVerdict): ReturnCheck =
                ReturnCheck(verdict == ReturnVerdict.ALLOWED, verdict.name.takeIf { verdict != ReturnVerdict.ALLOWED })
        }
    }

    data class Violation(
        val violationId: Long,
        val zoneId: Long,
        val enteredAt: Instant,
        val exitedAt: Instant?,
        val slowedDown: Boolean,
    ) {
        companion object {
            fun from(v: ZoneViolation): Violation = Violation(v.id, v.zoneId, v.enteredAt, v.exitedAt, v.slowedDown)
        }
    }
}
