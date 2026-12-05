package com.whik.infrastructure.telemetry

import com.whik.domain.telemetry.LocationReport
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface LocationReportJpaRepository : JpaRepository<LocationReport, Long> {
    /** 대량 삭제는 엔티티를 읽지 않고 한 번의 DELETE로 한다 */
    @Modifying
    @Query("delete from LocationReport r where r.receivedAt < :cutoff")
    fun deleteReceivedBefore(cutoff: Instant): Int
}
