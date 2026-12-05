package com.whik.domain.pass

import java.time.LocalDate

interface PassUsageRepository {
    fun save(usage: PassUsage): PassUsage

    fun find(
        memberPassId: Long,
        usageDate: LocalDate,
    ): PassUsage?
}
