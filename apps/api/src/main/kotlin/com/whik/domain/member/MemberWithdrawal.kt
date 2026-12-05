package com.whik.domain.member

import com.whik.domain.identity.IdentityVerification
import com.whik.domain.identity.WithdrawnIdentity
import com.whik.domain.payment.PaymentMethod
import java.time.Instant

/**
 * 탈퇴 처리 (회원·본인인증·약관·카드). 데이터 분류표(기능 MVP 설계 4장)대로 파기한다.
 *
 * - 회원: WITHDRAWN (행은 남긴다. 대여·결제 기록이 5년 동안 참조한다)
 * - 약관 동의: 철회 시각을 남긴다
 * - 카드: 빌링키·카드 정보 파기 (행은 결제 기록이 참조)
 * - 본인인증·면허: 행 삭제는 저장소 일이라 application이 한다. 여기서는 재가입 제한용 CI 블라인드 인덱스만 따로 남긴다
 */
object MemberWithdrawal {
    fun withdraw(
        member: Member,
        identity: IdentityVerification?,
        agreements: List<TermsAgreement>,
        paymentMethods: List<PaymentMethod>,
        at: Instant,
    ): WithdrawnIdentity? {
        member.withdraw(at)
        agreements.forEach { it.withdraw(at) }
        paymentMethods.forEach { it.delete(at) }
        return identity?.let { WithdrawnIdentity.of(it.ciIndex, at) }
    }
}
