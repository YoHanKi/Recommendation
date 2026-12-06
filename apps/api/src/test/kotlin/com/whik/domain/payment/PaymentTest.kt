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

    @Test
    fun `예약이 걸린 동안 다른 취소로 CANCELED가 됐다면, 예약을 되돌릴 때 PARTIAL_CANCELED로 고친다`() {
        val payment = approvedPayment()
        val pending = payment.beginCancel(1000, "보상", now)
        payment.applyCancelResult(pending.transaction, PgResult.Unknown("응답 시간 초과"), now)
        val rest = payment.beginCancel(null, "환불", now)
        payment.applyCancelResult(rest.transaction, PgResult.Success(Cancellation(1650, 1000)), now)
        assertThat(payment.status).isEqualTo(PaymentStatus.CANCELED)

        payment.applyCancelResult(pending.transaction, PgResult.Declined("NOT_CANCELABLE", "불가"), now)

        assertThat(payment.balanceAmount).isEqualTo(1000)
        assertThat(payment.status).isEqualTo(PaymentStatus.PARTIAL_CANCELED)
    }

    // ---------- 결과 모름 취소 대사 ----------

    @Test
    fun `결과 모름 취소 - PG 남은 금액이 우리 잔액과 같으면 반영된 것으로 확정한다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

        val outcome = payment.applyCancelInquiryResult(cancel.transaction, remaining(1650), inquiry, listOf(cancel.transaction), later)

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.CONFIRMED)
        assertThat(payment.status).isEqualTo(PaymentStatus.PARTIAL_CANCELED)
        assertThat(payment.balanceAmount).isEqualTo(1650)
        assertThat(cancel.transaction.status).isEqualTo(PgTransactionStatus.SUCCEEDED)
    }

    @Test
    fun `결과 모름 전액 취소가 PG에 반영됐으면 CANCELED로 확정한다`() {
        val (payment, cancel) = unknownCancel(null)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

        payment.applyCancelInquiryResult(cancel.transaction, remaining(0), inquiry, listOf(cancel.transaction), later)

        assertThat(payment.status).isEqualTo(PaymentStatus.CANCELED)
        assertThat(payment.balanceAmount).isZero()
    }

    @Test
    fun `결과 모름 취소 - PG 남은 금액이 우리 잔액 + 취소 금액이면 반영되지 않은 것이라 예약을 되돌린다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

        val outcome = payment.applyCancelInquiryResult(cancel.transaction, remaining(2650), inquiry, listOf(cancel.transaction), later)

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.RESTORED)
        assertThat(payment.status).isEqualTo(PaymentStatus.APPROVED)
        assertThat(payment.balanceAmount).isEqualTo(2650)
        assertThat(cancel.transaction.status).isEqualTo(PgTransactionStatus.DECLINED)
        assertThat(cancel.transaction.resultCode).isEqualTo(Payment.CANCEL_NOT_REFLECTED)
    }

    @Test
    fun `결과 모름 취소 - 판단할 수 없으면 아무것도 바꾸지 않는다`() {
        val cases: List<Pair<String, (Payment, CancelAttempt, CancelInquiryAttempt) -> CancelInquiryOutcome>> =
            listOf(
                "PG 남은 금액이 어느 쪽과도 다름" to { p, c, i -> p.applyCancelInquiryResult(c.transaction, remaining(2000), i, listOf(c.transaction), later) },
                "조회 실패" to { p, c, i -> p.applyCancelInquiryResult(c.transaction, PgResult.Unknown("응답 시간 초과"), i, listOf(c.transaction), later) },
                "조회 거절" to { p, c, i -> p.applyCancelInquiryResult(c.transaction, PgResult.Declined("NOT_FOUND_PAYMENT", "없음"), i, listOf(c.transaction), later) },
                "요청 키로 찾은 취소 금액이 다름" to { p, c, i -> p.applyCancelInquiryResult(c.transaction, PgResult.Success(CancelCheck.Applied(500)), i, listOf(c.transaction), later) },
            )
        cases.forEach { (case, apply) ->
            val (payment, cancel) = unknownCancel(1000)
            val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

            val outcome = apply(payment, cancel, inquiry)

            assertThat(outcome).`as`(case).isEqualTo(CancelInquiryOutcome.UNRESOLVED)
            assertThat(payment.balanceAmount).`as`(case).isEqualTo(1650)
            assertThat(payment.status).`as`(case).isEqualTo(PaymentStatus.APPROVED)
            assertThat(cancel.transaction.status).`as`(case).isEqualTo(PgTransactionStatus.UNKNOWN)
        }
    }

    @Test
    fun `결과 모르는 취소가 둘이면 PG 남은 금액이 어느 취소를 반영했는지 가릴 수 없어 그대로 둔다`() {
        val (payment, first) = unknownCancel(1000)
        val second = payment.beginCancel(500, "보상", now)
        payment.applyCancelResult(second.transaction, PgResult.Unknown("응답 시간 초과"), now)
        val inquiry = payment.cancelInquiryOf(first.transaction)!!

        val outcome = payment.applyCancelInquiryResult(first.transaction, remaining(1150), inquiry, listOf(first.transaction, second.transaction), later)

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.UNRESOLVED)
        assertThat(payment.balanceAmount).isEqualTo(1150)
        assertThat(first.transaction.status).isEqualTo(PgTransactionStatus.UNKNOWN)
    }

    @Test
    fun `조회하는 사이 우리 잔액이 바뀌었으면 PG 남은 금액이 어느 시점 값인지 몰라 그대로 둔다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!
        val other = payment.beginCancel(500, "보상", now)
        payment.applyCancelResult(other.transaction, PgResult.Success(Cancellation(500, 1150)), now)

        val outcome = payment.applyCancelInquiryResult(cancel.transaction, remaining(1650), inquiry, listOf(cancel.transaction), later)

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.UNRESOLVED)
        assertThat(payment.balanceAmount).isEqualTo(1150)
    }

    @Test
    fun `요청 키로 찾은 취소 거래(이지페이)가 금액까지 같으면 반영된 것으로 확정한다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

        val outcome = payment.applyCancelInquiryResult(cancel.transaction, PgResult.Success(CancelCheck.Applied(1000)), inquiry, listOf(cancel.transaction), later)

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.CONFIRMED)
        assertThat(payment.status).isEqualTo(PaymentStatus.PARTIAL_CANCELED)
    }

    @Test
    fun `하루가 지나도 판단할 수 없으면 수동 확인 대상으로 알린다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!

        val outcome =
            payment.applyCancelInquiryResult(cancel.transaction, PgResult.Unknown("조회 실패"), inquiry, listOf(cancel.transaction), now.plus(Payment.MANUAL_CHECK_AFTER))

        assertThat(outcome).isEqualTo(CancelInquiryOutcome.NEEDS_MANUAL_CHECK)
        assertThat(payment.balanceAmount).isEqualTo(1650)
    }

    @Test
    fun `이미 확정된 취소는 조회 대상이 아니고, 결과를 다시 반영하지 않는다`() {
        val (payment, cancel) = unknownCancel(1000)
        val inquiry = payment.cancelInquiryOf(cancel.transaction)!!
        payment.applyCancelInquiryResult(cancel.transaction, remaining(2650), inquiry, listOf(cancel.transaction), later)

        assertThat(payment.cancelInquiryOf(cancel.transaction)).isNull()
        val again = payment.applyCancelInquiryResult(cancel.transaction, remaining(2650), inquiry, emptyList(), later)
        assertThat(again).isEqualTo(CancelInquiryOutcome.ALREADY_SETTLED)
        assertThat(payment.balanceAmount).isEqualTo(2650)
    }

    @Test
    fun `승인 요청 기록은 취소 조회 대상이 아니다`() {
        val payment = Payment.create(1L, 1L, 2650, now)
        val attempt = payment.beginApproval(card, now)!!

        assertThat(payment.cancelInquiryOf(attempt.transaction)).isNull()
    }

    private val later = now.plusSeconds(180)

    private fun remaining(balance: Long): PgResult<CancelCheck> = PgResult.Success(CancelCheck.Remaining(balance))

    /** 승인된 2,650원 결제에 [amount]원(null이면 전액) 취소를 보냈는데 결과를 모른다 */
    private fun unknownCancel(amount: Long?): Pair<Payment, CancelAttempt> {
        val payment = approvedPayment()
        val cancel = payment.beginCancel(amount, "보상", now)
        payment.applyCancelResult(cancel.transaction, PgResult.Unknown("응답 시간 초과"), now)
        return payment to cancel
    }

    private fun approvedPayment(): Payment {
        val payment = Payment.create(1L, 1L, 2650, now)
        val attempt = payment.beginApproval(card, now)!!
        payment.applyApprovalResult(attempt.transaction, PgResult.Success(Approval("pk_1", 2650)), now)
        return payment
    }
}
