package com.whik.presentation.zone

import com.whik.application.zone.ZoneViolationService
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class ZoneViolationController(
    private val violationService: ZoneViolationService,
) : ZoneViolationApiSpec {
    @GetMapping("/api/v1/rentals/{rentalId}/zone-violations")
    override fun violations(
        @PathVariable rentalId: Long,
    ): List<ZoneResponse.Violation> = violationService.violationsOf(rentalId).map(ZoneResponse.Violation::from)
}
