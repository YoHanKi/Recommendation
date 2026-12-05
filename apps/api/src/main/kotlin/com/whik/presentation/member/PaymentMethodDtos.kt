package com.whik.presentation.member

import com.whik.application.member.PaymentMethodResult
import com.whik.application.member.RegistrationResult
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull

/**
 * @property authToken 토스 authKey 또는 이지페이 authorizationId
 */
data class CompleteRegistrationRequest(
    @field:NotNull val registrationId: Long?,
    @field:NotBlank val authToken: String,
) {
    override fun toString(): String = "CompleteRegistrationRequest(registrationId=$registrationId, authToken=****)"
}

data class RegistrationResponse(
    val registrationId: Long,
    val pgProvider: String,
    val customerKey: String?,
    val authPageUrl: String?,
) {
    companion object {
        fun from(result: RegistrationResult): RegistrationResponse =
            RegistrationResponse(result.registrationId, result.pgProvider, result.customerKey, result.authPageUrl)
    }
}

data class PaymentMethodResponse(
    val paymentMethodId: Long,
    val pgProvider: String,
    val cardCompany: String?,
    val cardLast4: String?,
) {
    companion object {
        fun from(result: PaymentMethodResult): PaymentMethodResponse =
            PaymentMethodResponse(result.paymentMethodId, result.pgProvider, result.cardCompany, result.cardLast4)
    }
}
