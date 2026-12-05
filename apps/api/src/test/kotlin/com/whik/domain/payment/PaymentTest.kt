package com.whik.domain.payment

import com.whik.support.error.ErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

class PaymentTest {
    private val now = Instant.parse("2026-12-05T03:00:00Z")
    private val card = PaymentMethod.register(1L, PgProvider.TOSS_PAYMENTS, IssuedBillingKey(BillingKey("bk"), "신한", "433012******1234"), "ck", now)

    @Test
    fun `READY가 아니면 승인을 시작하지 않는다 (이벤트와 누락 스캔이 겹쳐도 한 번만)`() {
        val payment = Payment.create(1L, 1L, 2650, now)

        assertThat(payment.beginApproval(card, now)).isNotNull
        assertThat(payment.status).isEqualTo(PaymentStatus.IN_PROGRESS)
        assertThat(payment.beginApproval(card, now)).isNull()
    }

    @Test
    fun `쓸 카드가 없으면 PG를 부르지 않고 실패로 끝낸다`() {
        val payment = Payment.create(1L, 1L, 2650, now)
        card.delete(now)

        assertThat(payment.beginApproval(card, now)).isNull()
        assertThat(payment.status).isEqualTo(PaymentStatus.FAILED)
        assertThat(payment.failureCode).isEqualTo(Payment.NO_PAYMENT_METHOD)
    }

    @Test
    fun `요청을 보내지 못했으면 READY로 돌아가 다시 시도할 수 있다`() {
        val payment = Payment.create(1L, 1L, 2650, now)
        val attempt = payment.beginApproval(card, now)!!

        payment.applyApprovalResult(attempt.transaction, PgResult.NotSent("서킷 열림"), now)

        assertThat(payment.status).isEqualTo(PaymentStatus.READY)
        assertThat(attempt.transaction.status).isEqualTo(PgTransactionStatus.NOT_SENT)
    }

    @Test
    fun `재결제는 실패한 결제만, 새 주문 번호로 연다`() {
        val payment = Payment.create(1L, 1L, 2650, now)
        assertThatThrownBy { payment.reopenForRetry() }.extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_NOT_RETRYABLE)

        val attempt = payment.beginApproval(card, now)!!
        payment.applyApprovalResult(attempt.transaction, PgResult.Declined("REJECT_CARD_PAYMENT", "한도 초과"), now)
        val declinedOrderId = payment.orderId
        payment.reopenForRetry()

        assertThat(payment.status).isEqualTo(PaymentStatus.READY)
        assertThat(payment.orderId).isNotEqualTo(declinedOrderId)
    }

    @Test
    fun `취소는 잔액을 먼저 예약하고, 거절되면 되돌리고, 결과를 모르면 예약을 유지한다`() {
        val payment = approvedPayment()

        val declined = payment.beginCancel(1000, "보상", now)
        assertThat(payment.balanceAmount).isEqualTo(1650)
        payment.applyCancelResult(declined.transaction, PgResult.Declined("NOT_CANCELABLE", "불가"), now)
        assertThat(payment.balanceAmount).isEqualTo(2650)

        val unknown = payment.beginCancel(1000, "보상", now)
        payment.applyCancelResult(unknown.transaction, PgResult.Unknown("응답 시간 초과"), now)
        assertThat(payment.balanceAmount).isEqualTo(1650)
        assertThat(payment.status).isEqualTo(PaymentStatus.APPROVED)
    }

    @Test
    fun `처음부터 전액을 취소할 때만 금액 없이(전액 취소로) 보낸다`() {
        assertThat(approvedPayment().beginCancel(null, "환불", now).request.amount).isNull()

        val payment = approvedPayment()
        payment.applyCancelResult(payment.beginCancel(1000, "보상", now).transaction, PgResult.Success(Cancellation(1000, 1650)), now)
        assertThat(payment.beginCancel(null, "환불", now).request.amount).isEqualTo(1650)
    }

    @Test
    fun `요금이 0원이면 PG를 부르지 않고 바로 승인으로 둔다`() {
        val payment = Payment.create(1L, 1L, 0, now)

        assertThat(payment.status).isEqualTo(PaymentStatus.APPROVED)
        assertThat(payment.beginApproval(card, now)).isNull()
    }

    private fun approvedPayment(): Payment {
        val payment = Payment.create(1L, 1L, 2650, now)
        val attempt = payment.beginApproval(card, now)!!
        payment.applyApprovalResult(attempt.transaction, PgResult.Success(Approval("pk_1", 2650)), now)
        return payment
    }
}
