package com.whik.application.penalty

import com.whik.domain.penalty.Penalty
import java.time.Instant

/** 패널티 유스케이스 출력 */
class PenaltyResult private constructor() {
    data class Detail(
        val penaltyId: Long,
        val rentalId: Long,
        val type: String,
        val feeAmount: Long,
        val feeStatus: String,
        val createdAt: Instant,
    ) {
        companion object {
            fun from(p: Penalty): Detail = Detail(p.id, p.rentalId, p.type.name, p.feeAmount, p.feeStatus.name, p.createdAt)
        }
    }

    /** @property suspendedUntil 이번 위반으로 정지됐으면 정지 끝 시각 */
    data class Issued(
        val penalty: Detail,
        val suspendedUntil: Instant?,
    )

    data class Suspension(
        val memberId: Long,
        val status: String,
        val suspendedUntil: Instant?,
    )
}
