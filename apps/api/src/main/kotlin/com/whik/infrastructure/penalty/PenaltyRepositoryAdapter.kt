package com.whik.infrastructure.penalty

import com.whik.domain.penalty.Penalty
import com.whik.domain.penalty.PenaltyRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PenaltyRepositoryAdapter(
    private val jpa: PenaltyJpaRepository,
) : PenaltyRepository {
    override fun save(penalty: Penalty): Penalty = jpa.save(penalty)

    override fun countByMemberIdSince(
        memberId: Long,
        since: Instant,
    ): Int = jpa.countByMemberIdAndCreatedAtGreaterThanEqual(memberId, since)

    override fun findByMemberId(memberId: Long): List<Penalty> = jpa.findByMemberIdOrderByCreatedAtDescIdDesc(memberId)
}
