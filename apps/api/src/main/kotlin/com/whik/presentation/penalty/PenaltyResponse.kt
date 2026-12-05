package com.whik.presentation.penalty

import com.whik.application.penalty.PenaltyResult
import java.time.Instant

/** 패널티 API 응답 */
class PenaltyResponse private constructor() {
    /** @property feeStatus NONE(청구 없음), UNBILLED(청구 대기) */
    data class Detail(
        val penaltyId: Long,
        val rentalId: Long,
        val type: String,
        val feeAmount: Long,
        val feeStatus: String,
        val createdAt: Instant,
    ) {
        companion object {
            fun from(r: PenaltyResult.Detail): Detail = Detail(r.penaltyId, r.rentalId, r.type, r.feeAmount, r.feeStatus, r.createdAt)
        }
    }

    /** @property suspendedUntil 이번 위반으로 정지됐으면 정지 끝 시각, 아니면 null */
    data class Issued(
        val penalty: Detail,
        val suspendedUntil: Instant?,
    ) {
        companion object {
            fun from(r: PenaltyResult.Issued): Issued = Issued(Detail.from(r.penalty), r.suspendedUntil)
        }
    }

    data class Suspension(
        val memberId: Long,
        val status: String,
        val suspendedUntil: Instant?,
    ) {
        companion object {
            fun from(r: PenaltyResult.Suspension): Suspension = Suspension(r.memberId, r.status, r.suspendedUntil)
        }
    }
}
