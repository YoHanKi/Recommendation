package com.whik.domain.rental

/** 반납되어 요금이 확정됐다. 결제(결제 시작), 프로모션(초대 보상)이 받는다 */
data class RentalEnded(
    val rentalId: Long,
    val memberId: Long,
    val deviceId: Long,
    val amount: Long,
)
