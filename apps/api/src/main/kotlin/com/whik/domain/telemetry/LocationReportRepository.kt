package com.whik.domain.telemetry

interface LocationReportRepository {
    fun save(report: LocationReport): LocationReport
}
