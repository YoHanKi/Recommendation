package com.whik.infrastructure.telemetry

import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import org.springframework.stereotype.Repository

@Repository
class LocationReportRepositoryAdapter(
    private val jpa: LocationReportJpaRepository,
) : LocationReportRepository {
    override fun save(report: LocationReport): LocationReport = jpa.save(report)
}
