package com.whik.domain.member

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

/**
 * 탈퇴 조건: 이용 중이거나 결제가 끝나지 않은 대여가 있으면 탈퇴할 수 없다 (사용자 결정).
 * 탈퇴하면 카드(빌링키)를 파기해서 미납을 재결제할 수단이 없어지기 때문이다.
 */
object WithdrawalPolicy {
    fun check(
        member: Member,
        hasUnsettledRental: Boolean,
    ) {
        if (member.status == MemberStatus.WITHDRAWN) throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        if (hasUnsettledRental) throw WhikException(ErrorCode.WITHDRAWAL_BLOCKED)
    }
}
