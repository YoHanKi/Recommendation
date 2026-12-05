package com.whik.presentation.member

import com.whik.application.member.MemberResult
import java.time.Instant

/** 회원 API 응답 (마스킹한 값만) */
class MemberResponse private constructor() {
    data class Detail(
        val memberId: Long,
        val memberKey: String,
        val status: String,
        val maskedName: String,
        val maskedPhone: String,
    ) {
        companion object {
            fun from(r: MemberResult.Detail): Detail = Detail(r.memberId, r.memberKey, r.status, r.maskedName, r.maskedPhone)
        }
    }

    data class License(
        val status: String,
        val licenseType: String?,
        val maskedLicenseNumber: String,
        val nextVerificationAt: Instant,
    ) {
        companion object {
            fun from(r: MemberResult.License): License = License(r.status, r.licenseType, r.maskedLicenseNumber, r.nextVerificationAt)
        }
    }

    data class CardRegistration(
        val registrationId: Long,
        val pgProvider: String,
        val customerKey: String?,
        val authPageUrl: String?,
    ) {
        companion object {
            fun from(r: MemberResult.CardRegistration): CardRegistration =
                CardRegistration(r.registrationId, r.pgProvider, r.customerKey, r.authPageUrl)
        }
    }

    data class Card(
        val paymentMethodId: Long,
        val pgProvider: String,
        val cardCompany: String?,
        val cardLast4: String?,
    ) {
        companion object {
            fun from(r: MemberResult.Card): Card = Card(r.paymentMethodId, r.pgProvider, r.cardCompany, r.cardLast4)
        }
    }
}
