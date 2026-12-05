package com.whik.presentation.member

import com.whik.application.member.PaymentMethodService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members/me/payment-methods")
class PaymentMethodController(
    private val paymentMethodService: PaymentMethodService,
) : PaymentMethodApiSpec {
    @PostMapping("/registrations")
    @ResponseStatus(HttpStatus.CREATED)
    override fun startRegistration(
        @CurrentMemberId memberId: Long,
    ): MemberResponse.CardRegistration = MemberResponse.CardRegistration.from(paymentMethodService.startRegistration(memberId))

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun complete(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: MemberRequest.CompleteCardRegistration,
    ): MemberResponse.Card = MemberResponse.Card.from(paymentMethodService.complete(memberId, request.registrationId!!, request.authToken))

    @DeleteMapping("/{paymentMethodId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun delete(
        @CurrentMemberId memberId: Long,
        @PathVariable paymentMethodId: Long,
    ) = paymentMethodService.delete(memberId, paymentMethodId)
}
