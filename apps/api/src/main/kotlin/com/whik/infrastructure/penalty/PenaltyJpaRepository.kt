package com.whik.infrastructure.penalty

import com.whik.domain.penalty.Penalty
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface PenaltyJpaRepository : JpaRepository<Penalty, Long> {
    fun countByMemberIdAndCreatedAtGreaterThanEqual(
        memberId: Long,
        since: Instant,
    ): Int

    fun findByMemberIdOrderByCreatedAtDescIdDesc(memberId: Long): List<Penalty>
}
