package com.whik.application.zone

import com.whik.domain.zone.ZoneViolationRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 운행 금지 구역 위반 기록: 대여가 끝나면 닫고, 관리자가 대여별로 본다 */
@Service
class ZoneViolationService(
    private val violationRepository: ZoneViolationRepository,
    private val clock: Clock,
) {
    @Transactional
    fun closeForRental(rentalId: Long) {
        violationRepository.findOpenByRentalId(rentalId)?.close(clock.instant())
    }

    @Transactional(readOnly = true)
    fun violationsOf(rentalId: Long): List<ZoneResult.Violation> = violationRepository.findByRentalId(rentalId).map(ZoneResult.Violation::from)
}
