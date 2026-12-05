package com.whik.infrastructure.pass

import com.whik.domain.pass.MemberPass
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface MemberPassJpaRepository : JpaRepository<MemberPass, Long> {
    fun findFirstByMemberIdAndStartsAtLessThanEqualAndEndsAtAfterOrderByEndsAtDesc(
        memberId: Long,
        startsAt: Instant,
        endsAt: Instant,
    ): MemberPass?

    fun findByMemberIdOrderByGrantedAtDescIdDesc(memberId: Long): List<MemberPass>
}
