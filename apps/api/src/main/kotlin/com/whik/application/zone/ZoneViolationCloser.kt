package com.whik.application.zone

import com.whik.domain.rental.RentalEnded
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** 대여가 끝나면 열린 운행 금지 위반 기록을 닫는다 (반납 뒤에는 위치 보고로 구역을 판정하지 않으므로) */
@Component
class ZoneViolationCloser(
    private val violationService: ZoneViolationService,
) {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RentalEnded) {
        violationService.closeForRental(event.rentalId)
    }
}
