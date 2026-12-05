package com.whik.presentation.member

import com.whik.application.member.PaymentMethodResult
import com.whik.application.member.PaymentMethodService
import com.whik.application.member.RegistrationResult
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/members/me/payment-methods")
class PaymentMethodController(
    private val paymentMethodService: PaymentMethodService,
) {
    /** 카드 등록 시작: 어느 PG의 등록창을 어떻게 열지 알려 준다. */
    @PostMapping("/registrations")
    @ResponseStatus(HttpStatus.CREATED)
    fun startRegistration(
        @CurrentMemberId memberId: Long,
    ): RegistrationResponse = RegistrationResponse.from(paymentMethodService.startRegistration(memberId))

    /** 카드 등록 완료: 등록창이 돌려준 인증 값으로 빌링키를 발급받는다. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun complete(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: CompleteRegistrationRequest,
    ): PaymentMethodResponse =
        PaymentMethodResponse.from(paymentMethodService.complete(memberId, request.registrationId!!, request.authToken))

    @DeleteMapping("/{paymentMethodId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @CurrentMemberId memberId: Long,
        @PathVariable paymentMethodId: Long,
    ) = paymentMethodService.delete(memberId, paymentMethodId)
}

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
