package com.whik.infrastructure.operation

import com.whik.domain.operation.FaultReport
import org.springframework.data.jpa.repository.JpaRepository

interface FaultReportJpaRepository : JpaRepository<FaultReport, Long>
