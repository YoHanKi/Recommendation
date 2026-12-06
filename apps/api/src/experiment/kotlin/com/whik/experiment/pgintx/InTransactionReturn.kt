package com.whik.experiment.pgintx

import com.whik.application.payment.PaymentService
import com.whik.application.rental.RentalResult
import com.whik.application.rental.ReturnService
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 조건 A: "반납하고 결제까지 한 번에 묶자"며 누군가 바깥에 @Transactional을 붙인 상황.
 *
 * ReturnService.returnDevice(@Transactional)와 PaymentService의 구간 트랜잭션(TransactionRunner = TransactionTemplate,
 * 기본 전파 REQUIRED)이 모두 이 트랜잭션에 합류한다. 그래서 "저장 → PG 호출 → 결과 저장"으로 나눈 구간이 의미를 잃고,
 * PG 응답을 기다리는 동안 이 요청이 커넥션을 쥔 채 트랜잭션을 열어 둔다 (PostgreSQL에서는 idle in transaction).
 */
@Component
class InTransactionReturn(
    private val returnService: ReturnService,
    private val paymentService: PaymentService,
) {
    @Transactional
    fun returnAndPay(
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
