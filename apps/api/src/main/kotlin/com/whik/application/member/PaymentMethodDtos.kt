package com.whik.application.member

import com.whik.domain.payment.PaymentMethod

/**
 * @property customerKey 토스: 앱이 등록창 SDK에 넘길 구매자 키
 * @property authPageUrl 이지페이: 앱이 열 등록창 주소
 */
data class RegistrationResult(
    val registrationId: Long,
    val pgProvider: String,
    val customerKey: String?,
    val authPageUrl: String?,
)

data class PaymentMethodResult(
    val paymentMethodId: Long,
    val pgProvider: String,
    val cardCompany: String?,
    val cardLast4: String?,
) {
    companion object {
        fun from(method: PaymentMethod): PaymentMethodResult =
            PaymentMethodResult(method.id, method.pgProvider.name, method.cardCompany, method.cardLast4)
    }
}
