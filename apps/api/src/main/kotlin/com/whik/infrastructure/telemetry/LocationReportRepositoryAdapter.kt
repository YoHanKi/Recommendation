package com.whik.infrastructure.telemetry

import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface LocationReportJpaRepository : JpaRepository<LocationReport, Long>

@Repository
class LocationReportRepositoryAdapter(
    private val jpa: LocationReportJpaRepository,
) : LocationReportRepository {
    override fun save(report: LocationReport): LocationReport = jpa.save(report)
}
