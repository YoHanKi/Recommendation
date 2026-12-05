package com.whik.application.rental

import com.whik.domain.rental.Reservation
import java.time.Instant

/** 예약 유스케이스 출력 */
class ReservationResult private constructor() {
    data class Detail(
        val reservationId: Long,
        val deviceId: Long,
        val status: String,
        val reservedAt: Instant,
        val expiresAt: Instant,
    ) {
        companion object {
            fun from(r: Reservation): Detail = Detail(r.id, r.deviceId, r.status.name, r.reservedAt, r.expiresAt)
        }
    }
}
