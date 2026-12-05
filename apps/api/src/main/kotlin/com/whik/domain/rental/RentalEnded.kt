package com.whik.domain.rental

/** 반납되어 요금이 확정됐다. 결제 도메인이 받아서 결제를 시작한다. */
data class RentalEnded(
    val rentalId: Long,
    val memberId: Long,
    val amount: Long,
)
