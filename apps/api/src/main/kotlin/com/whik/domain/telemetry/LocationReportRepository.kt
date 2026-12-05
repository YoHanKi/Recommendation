package com.whik.domain.telemetry

import java.time.Instant

interface LocationReportRepository {
    fun save(report: LocationReport): LocationReport

    /** 보존 기한이 지난 보고를 지운다 (서버가 받은 시각 기준). 지운 수를 돌려준다 */
    fun deleteReceivedBefore(cutoff: Instant): Int
}
