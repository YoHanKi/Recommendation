package com.whik.application.member

import com.whik.domain.identity.DriverLicense
import com.whik.domain.identity.IdentityVerification
import com.whik.domain.member.Member
import com.whik.domain.payment.PaymentMethod
import java.time.Instant

/** 회원 유스케이스 출력. 개인정보는 분류표의 "응답·화면" 열대로 마스킹한 값만 담는다 */
class MemberResult private constructor() {
    data class Detail(
        val memberId: Long,
        val memberKey: String,
        val status: String,
        val maskedName: String,
        val maskedPhone: String,
    ) {
        companion object {
            fun of(
                member: Member,
                identity: IdentityVerification,
                now: Instant,
            ): Detail =
                Detail(
                    memberId = member.id,
                    memberKey = member.memberKey,
                    status = member.displayStatusAt(now).name,
                    maskedName = identity.name.masked(),
                    maskedPhone = identity.phone.masked(),
                )
        }
    }

    data class License(
        val status: String,
        val licenseType: String?,
        val maskedLicenseNumber: String,
        val nextVerificationAt: Instant,
    ) {
        companion object {
            fun from(license: DriverLicense): License =
                License(
                    status = license.status.name,
                    licenseType = license.licenseType?.name,
                    maskedLicenseNumber = license.licenseNumber.masked(),
                    nextVerificationAt = license.nextVerificationAt,
                )
        }
    }

    /**
     * @property customerKey 토스: 앱이 등록창 SDK에 넘길 구매자 키
     * @property authPageUrl 이지페이: 앱이 열 등록창 주소
     */
    data class CardRegistration(
        val registrationId: Long,
        val pgProvider: String,
        val customerKey: String?,
        val authPageUrl: String?,
    )

    data class Card(
        val paymentMethodId: Long,
        val pgProvider: String,
        val cardCompany: String?,
        val cardLast4: String?,
    ) {
        companion object {
            fun from(method: PaymentMethod): Card = Card(method.id, method.pgProvider.name, method.cardCompany, method.cardLast4)
        }
    }
}
