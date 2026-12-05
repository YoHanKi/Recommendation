package com.whik.domain.member

import com.whik.domain.identity.BirthDate
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import java.time.LocalDate

/**
 * 가입 규칙. 약관(회원 도메인)과 본인인증 결과(본인인증 도메인)를 함께 보므로 정책 object로 둔다.
 * application은 필요한 값을 읽어 넘기기만 한다.
 */
object JoinPolicy {
    /** 원동기장치자전거 면허를 딸 수 있는 나이. 출시 전 도로교통법 기준을 다시 확인한다. */
    const val MINIMUM_AGE = 16

    fun check(
        birthDate: BirthDate,
        agreedTerms: Set<TermsType>,
        alreadyJoined: Boolean,
        today: LocalDate,
        rejoinRestricted: Boolean = false,
    ) {
        if (alreadyJoined) throw WhikException(ErrorCode.ALREADY_JOINED)
        if (rejoinRestricted) throw WhikException(ErrorCode.REJOIN_RESTRICTED)
        if (!agreedTerms.containsAll(TermsType.REQUIRED_FOR_JOIN)) throw WhikException(ErrorCode.REQUIRED_TERMS_NOT_AGREED)
        if (birthDate.ageAt(today) < MINIMUM_AGE) throw WhikException(ErrorCode.UNDER_AGE)
    }
}
