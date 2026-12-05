package com.whik.application.rental

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 예약 만료의 입구. 만료돼도 배치 전까지 기기가 RESERVED로 남을 수 있다 (최대 주기만큼) */
@Component
@ConditionalOnProperty("whik.reservation.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class ReservationScheduler(
    private val reservationService: ReservationService,
) {
    @Scheduled(fixedDelayString = "\${whik.reservation.scheduling.expire-delay:30s}")
    fun expireOverdue() {
        reservationService.expireOverdue()
    }
}
