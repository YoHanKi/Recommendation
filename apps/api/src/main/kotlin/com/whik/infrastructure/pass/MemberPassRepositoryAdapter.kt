package com.whik.infrastructure.pass

import com.whik.domain.pass.MemberPass
import com.whik.domain.pass.MemberPassRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class MemberPassRepositoryAdapter(
    private val jpa: MemberPassJpaRepository,
) : MemberPassRepository {
    override fun save(pass: MemberPass): MemberPass = jpa.save(pass)

    override fun findValidAt(
        memberId: Long,
        at: Instant,
    ): MemberPass? = jpa.findFirstByMemberIdAndStartsAtLessThanEqualAndEndsAtAfterOrderByEndsAtDesc(memberId, at, at)

    override fun findByMemberId(memberId: Long): List<MemberPass> = jpa.findByMemberIdOrderByGrantedAtDescIdDesc(memberId)
}
