package com.whik.application.payment

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 결제 안전망 배치의 입구. 각 작업은 서비스 메서드 한 번만 부른다.
 *
 * 서버를 여러 대 띄우면 서버마다 돈다. 같은 결제를 동시에 집어도 Payment의 낙관적 락이 한 번만 승인하게 하지만,
 * 조회 부하는 서버 수만큼 늘어난다 (그때 분산 스케줄 락을 비교한다).
 */
@Component
@ConditionalOnProperty("whik.payment.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class PaymentScheduler(
    private val paymentService: PaymentService,
    private val reconcileService: PaymentReconcileService,
) {
    @Scheduled(fixedDelayString = "\${whik.payment.scheduling.missed-payment-delay:60s}")
    fun payMissedRentals() {
        paymentService.payMissedRentals()
    }

    @Scheduled(fixedDelayString = "\${whik.payment.scheduling.reconcile-delay:60s}")
    fun reconcileUnknown() {
        reconcileService.reconcileUnknown()
    }

    @Scheduled(fixedDelayString = "\${whik.payment.scheduling.reconcile-delay:60s}")
    fun reconcileUnknownCancels() {
        reconcileService.reconcileUnknownCancels()
    }
}
