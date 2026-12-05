package com.whik.domain.rental

import com.whik.domain.identity.DriverLicense
import com.whik.domain.identity.IdentityVerification
import com.whik.domain.member.JoinPolicy
import com.whik.domain.member.Member
import com.whik.domain.payment.PaymentMethod
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import com.whik.support.time.ServiceTime
import java.time.Instant

/**
 * 대여 자격. 회원·본인인증·면허·결제수단·대여 이력 여러 도메인을 함께 보므로 정책 object로 둔다.
 * application은 필요한 것을 읽어 넘기기만 한다. 실패 이유마다 다른 오류를 던져 앱이 다음 할 일을 안내할 수 있게 한다.
 */
object RentalEligibilityPolicy {
    fun check(
        member: Member?,
        identity: IdentityVerification?,
        license: DriverLicense?,
        paymentMethod: PaymentMethod?,
        hasUnpaidRental: Boolean,
        hasActiveRental: Boolean,
        now: Instant,
    ) {
        if (member == null || identity == null) throw WhikException(ErrorCode.MEMBER_NOT_ACTIVE)
        if (member.isSuspendedAt(now)) throw WhikException(ErrorCode.MEMBER_SUSPENDED)
        if (!member.isActiveAt(now)) throw WhikException(ErrorCode.MEMBER_NOT_ACTIVE)
        if (identity.ageAt(ServiceTime.dateOf(now)) < JoinPolicy.MINIMUM_AGE) throw WhikException(ErrorCode.UNDER_AGE)
        if (license == null || !license.isValidAt(now)) throw WhikException(ErrorCode.LICENSE_REQUIRED)
        if (paymentMethod == null || !paymentMethod.isActive()) throw WhikException(ErrorCode.PAYMENT_METHOD_REQUIRED)
        if (hasUnpaidRental) throw WhikException(ErrorCode.UNPAID_RENTAL_EXISTS)
        if (hasActiveRental) throw WhikException(ErrorCode.ACTIVE_RENTAL_EXISTS)
    }
}
