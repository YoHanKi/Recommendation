package com.whik.domain.rental

enum class ReservationStatus {
    ACTIVE,

    /** 예약한 기기를 빌렸다 */
    USED,
    CANCELED,
    EXPIRED,
}
