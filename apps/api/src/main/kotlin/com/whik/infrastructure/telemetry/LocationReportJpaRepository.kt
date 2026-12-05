package com.whik.infrastructure.telemetry

import com.whik.domain.telemetry.LocationReport
import org.springframework.data.jpa.repository.JpaRepository

interface LocationReportJpaRepository : JpaRepository<LocationReport, Long>
