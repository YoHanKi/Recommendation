package com.whik.domain.pass

import java.time.Instant

interface MemberPassRepository {
    fun save(pass: MemberPass): MemberPass

    /** [at]에 유효한 이용권 (여럿이면 가장 늦게 끝나는 것) */
    fun findValidAt(
        memberId: Long,
        at: Instant,
    ): MemberPass?

    /** 최근 지급 순 */
    fun findByMemberId(memberId: Long): List<MemberPass>
}
