package com.whik.experiment.pgintx

import com.whik.application.payment.PaymentService
import com.whik.application.rental.RentalResult
import com.whik.application.rental.ReturnService
import org.springframework.stereotype.Component

/**
 * 조건 B: 바깥 트랜잭션 없이 반납(커밋) → 결제(구간별 트랜잭션, PG 호출은 트랜잭션 밖)를 요청 스레드에서 차례로 부른다.
 * 반납 응답은 PG 응답만큼 늦지만, PG를 기다리는 동안 커넥션은 풀에 돌아가 있어야 한다 (OSIV가 꺼져 있을 때).
 * B+OSIV 조건은 같은 코드에 spring.jpa.open-in-view=true만 바꾼다.
 */
@Component
class SplitTransactionReturn(
    private val returnService: ReturnService,
    private val paymentService: PaymentService,
) {
    fun returnThenPay(
        memberId: Long,
        rentalId: Long,
        latitude: Double,
        longitude: Double,
    ): RentalResult.Detail {
        val result = returnService.returnDevice(memberId, rentalId, latitude, longitude)
        paymentService.payForRental(rentalId)
        return result
    }
}
