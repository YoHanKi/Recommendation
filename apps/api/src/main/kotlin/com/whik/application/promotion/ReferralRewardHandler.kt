package com.whik.application.promotion

import com.whik.domain.rental.RentalEnded
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** 반납 → 초대 보상. 결제 처리기와 같은 이벤트를 따로 받는다 */
@Component
class ReferralRewardHandler(
    private val referralService: ReferralService,
) {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: RentalEnded) {
        referralService.rewardOnRideEnded(event.memberId)
    }
}
