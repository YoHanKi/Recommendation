package com.whik.application.promotion

import com.whik.domain.member.MemberJoined
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** 가입 → 환영 쿠폰. 가입이 커밋된 뒤 비동기로 발급한다 (가입 응답이 기다리지 않는다). 서버가 그 사이 죽으면 발급이 빠진다 */
@Component
class WelcomeCouponHandler(
    private val couponService: CouponService,
) {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: MemberJoined) {
        couponService.issueWelcome(event.memberId)
    }
}
