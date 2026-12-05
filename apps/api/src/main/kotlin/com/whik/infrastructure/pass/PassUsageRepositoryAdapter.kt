package com.whik.infrastructure.pass

import com.whik.domain.pass.PassUsage
import com.whik.domain.pass.PassUsageRepository
import org.springframework.stereotype.Repository
import java.time.LocalDate

@Repository
class PassUsageRepositoryAdapter(
    private val jpa: PassUsageJpaRepository,
) : PassUsageRepository {
    override fun save(usage: PassUsage): PassUsage = jpa.save(usage)

    override fun find(
        memberPassId: Long,
        usageDate: LocalDate,
    ): PassUsage? = jpa.findByMemberPassIdAndUsageDate(memberPassId, usageDate)
}
