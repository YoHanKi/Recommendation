package com.whik.presentation.zone

import com.whik.application.zone.ZoneResult
import java.time.Instant

/** 지오펜스 API 응답 */
class ZoneResponse private constructor() {
    /** @property vertices [[위도, 경도], ...] */
    data class Detail(
        val zoneId: Long,
        val name: String,
        val type: String,
        val vertices: List<List<Double>>,
        val speedLimitKmh: Int?,
    ) {
        companion object {
            fun from(r: ZoneResult.Detail): Detail = Detail(r.zoneId, r.name, r.type, r.vertices, r.speedLimitKmh)
        }
    }

    data class ReturnCheck(
        val returnable: Boolean,
        val reason: String?,
    ) {
        companion object {
            fun from(r: ZoneResult.ReturnCheck): ReturnCheck = ReturnCheck(r.returnable, r.reason)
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
            fun from(r: ZoneResult.Violation): Violation = Violation(r.violationId, r.zoneId, r.enteredAt, r.exitedAt, r.slowedDown)
        }
    }
}
