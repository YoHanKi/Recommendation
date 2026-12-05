package com.whik.infrastructure.operation

import com.whik.domain.operation.FaultReport
import com.whik.domain.operation.FaultReportRepository
import org.springframework.stereotype.Repository

@Repository
class FaultReportRepositoryAdapter(
    private val jpa: FaultReportJpaRepository,
) : FaultReportRepository {
    override fun save(report: FaultReport): FaultReport = jpa.save(report)
}
