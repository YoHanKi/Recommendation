package com.whik.infrastructure.telemetry

import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class LocationReportRepositoryAdapter(
    private val jpa: LocationReportJpaRepository,
) : LocationReportRepository {
    override fun save(report: LocationReport): LocationReport = jpa.save(report)

    override fun deleteReceivedBefore(cutoff: Instant): Int = jpa.deleteReceivedBefore(cutoff)
}
