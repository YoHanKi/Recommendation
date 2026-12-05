package com.whik.presentation.rental

import com.whik.application.rental.RentalResult
import com.whik.application.rental.ReservationResult
import java.time.Instant

/** 대여 API 응답 */
class RentalResponse private constructor() {
    /**
     * @property status UNLOCKING(잠금 해제 대기), ACTIVE, ENDED, PAID, PAYMENT_FAILED, CANCELED(잠금 해제 실패, 요금 없음)
     * @property startedAt 기기가 잠금 해제를 응답한 시각 (과금 시작). 잠금 해제 전에는 null
     * @property endReason RETURNED(반납), FAULT(고장 신고, 요금 없음)
     */
    data class Detail(
        val rentalId: Long,
        val deviceId: Long,
        val status: String,
        val requestedAt: Instant,
        val startedAt: Instant?,
        val endedAt: Instant?,
        val endReason: String?,
        val fare: Fare?,
        val payment: Payment?,
    ) {
        companion object {
            fun from(r: RentalResult.Detail): Detail =
                Detail(r.rentalId, r.deviceId, r.status, r.requestedAt, r.startedAt, r.endedAt, r.endReason, r.fare?.let(Fare::from), r.payment?.let(Payment::from))
        }
    }

    /** @property passDiscount 이용권 할인, discount 쿠폰 할인. total = 잠금 해제 + 주행 + 야간 할증 − 이용권 할인 − 쿠폰 할인 */
    data class Fare(
        val unlockFee: Long,
        val rideFee: Long,
        val nightSurcharge: Long,
        val passDiscount: Long,
        val discount: Long,
        val total: Long,
    ) {
        companion object {
            fun from(f: RentalResult.Fare): Fare = Fare(f.unlockFee, f.rideFee, f.nightSurcharge, f.passDiscount, f.discount, f.total)
        }
    }

    data class Payment(
        val paymentId: Long,
        val status: String,
        val amount: Long,
    ) {
        companion object {
            fun from(p: RentalResult.Payment): Payment = Payment(p.paymentId, p.status, p.amount)
        }
    }

    data class Reservation(
        val reservationId: Long,
        val deviceId: Long,
        val status: String,
        val reservedAt: Instant,
        val expiresAt: Instant,
    ) {
        companion object {
            fun from(r: ReservationResult.Detail): Reservation = Reservation(r.reservationId, r.deviceId, r.status, r.reservedAt, r.expiresAt)
        }
    }
}
