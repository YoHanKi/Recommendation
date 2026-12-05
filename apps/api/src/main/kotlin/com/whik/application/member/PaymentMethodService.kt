package com.whik.application.member

import com.whik.application.payment.PaymentProperties
import com.whik.domain.member.MemberRepository
import com.whik.domain.payment.PaymentGatewayResolver
import com.whik.domain.payment.PaymentMethodRegistration
import com.whik.domain.payment.PaymentMethodRegistrationRepository
import com.whik.domain.payment.PaymentMethodRepository
import com.whik.domain.payment.orThrow
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.tx.TransactionRunner
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 카드 등록·삭제. PG 호출은 모두 트랜잭션 밖에서 한다.
 */
@Service
class PaymentMethodService(
    private val memberRepository: MemberRepository,
    private val registrationRepository: PaymentMethodRegistrationRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val gatewayResolver: PaymentGatewayResolver,
    private val properties: PaymentProperties,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    fun startRegistration(memberId: Long): MemberResult.CardRegistration {
        val registration =
            tx.write {
                memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
                registrationRepository.save(PaymentMethodRegistration.start(memberId, properties.defaultPg, clock.instant()))
            }
        val start = gatewayResolver.resolve(registration.pgProvider).startBillingKeyRegistration(registration.startRequest()).orThrow()
        return MemberResult.CardRegistration(registration.id, registration.pgProvider.name, start.customerKey, start.authPageUrl)
    }

    fun complete(
        memberId: Long,
        registrationId: Long,
        authToken: String,
    ): MemberResult.Card {
        val registration = tx.read { findRegistration(memberId, registrationId).also { it.ensurePending() } }
        val issued =
            gatewayResolver.resolve(registration.pgProvider)
                .issueBillingKey(registration.issueRequest(authToken, clock.instant()))
                .orThrow()

        return tx.write {
            // 트랜잭션 밖에서 읽은 엔티티는 준영속이라, 바꾸기 전에 다시 읽는다
            val method = findRegistration(memberId, registrationId).complete(issued, clock.instant())
            MemberResult.Card.from(paymentMethodRepository.save(method))
        }
    }

    fun delete(
        memberId: Long,
        paymentMethodId: Long,
    ) = tx.write {
        val method =
            paymentMethodRepository.findByIdAndMemberId(paymentMethodId, memberId)
                ?: throw WhikException(ErrorCode.PAYMENT_METHOD_NOT_FOUND)
        method.delete(clock.instant())
    }

    private fun findRegistration(
        memberId: Long,
        registrationId: Long,
    ): PaymentMethodRegistration =
        registrationRepository.findByIdAndMemberId(registrationId, memberId)
            ?: throw WhikException(ErrorCode.PAYMENT_METHOD_REGISTRATION_NOT_FOUND)
}
