package com.whik.infrastructure.pass

import com.whik.domain.pass.PassUsage
import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate

interface PassUsageJpaRepository : JpaRepository<PassUsage, Long> {
    fun findByMemberPassIdAndUsageDate(
        memberPassId: Long,
        usageDate: LocalDate,
    ): PassUsage?
}
