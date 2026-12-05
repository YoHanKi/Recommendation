package com.whik.domain.penalty

import com.whik.domain.member.Member
import java.time.Instant

/** 위반을 기록한 뒤 자동 정지 여부를 판단한다 (위반·회원 두 도메인). 이미 정지 중이면 기간을 늘리지 않는다 */
object SuspensionPolicy {
    /** @return 이번에 정지했으면 true */
    fun evaluate(
        member: Member,
        recentPenaltyCount: Int,
        rule: SuspensionRule,
        now: Instant,
    ): Boolean {
        if (recentPenaltyCount < rule.threshold || !member.isActiveAt(now)) return false
        member.suspend(now.plus(rule.suspension))
        return true
    }
}
