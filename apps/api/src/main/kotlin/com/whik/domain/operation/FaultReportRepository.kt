package com.whik.domain.operation

interface FaultReportRepository {
    fun save(report: FaultReport): FaultReport
}
