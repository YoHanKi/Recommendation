package com.whik.domain.penalty

import java.time.Instant

interface PenaltyRepository {
    fun save(penalty: Penalty): Penalty

    fun countByMemberIdSince(
        memberId: Long,
        since: Instant,
    ): Int

    /** 최근 순 */
    fun findByMemberId(memberId: Long): List<Penalty>
}
