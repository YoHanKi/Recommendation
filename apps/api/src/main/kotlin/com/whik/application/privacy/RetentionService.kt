package com.whik.application.privacy

import com.whik.domain.identity.WithdrawnIdentityRepository
import com.whik.domain.telemetry.LocationReport
import com.whik.domain.telemetry.LocationReportRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * 보존 기한이 지난 개인정보를 파기한다 (기능 MVP 설계 4장 분류표).
 * - 재가입 제한용 CI 블라인드 인덱스: 탈퇴 후 30일
 * - 위치 보고 원본: 받은 뒤 6개월
 * 대여·결제 기록(5년)은 개인정보가 없어 지금은 지우지 않는다. 5년 파기는 출시 전에 추가한다.
 */
@Service
class RetentionService(
    private val withdrawnIdentityRepository: WithdrawnIdentityRepository,
    private val locationReportRepository: LocationReportRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun purgeExpired(): PurgeResult {
        val now = clock.instant()
        val result =
            PurgeResult(
                withdrawnIdentities = withdrawnIdentityRepository.deletePurgeable(now),
                locationReports = locationReportRepository.deleteReceivedBefore(now.minus(LocationReport.RETENTION)),
            )
        log.info("보존 기한 파기 {}", result)
        return result
    }

    data class PurgeResult(
        val withdrawnIdentities: Int,
        val locationReports: Int,
    )
}
