package com.whik.presentation.rental

import com.whik.application.rental.RentalPauseService
import com.whik.support.web.CurrentMemberId
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/rentals/{rentalId}")
class RentalPauseController(
    private val pauseService: RentalPauseService,
) : RentalPauseApiSpec {
    @PostMapping("/pause")
    override fun pause(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
    ): RentalResponse.Detail = RentalResponse.Detail.from(pauseService.pause(memberId, rentalId))

    @PostMapping("/resume")
    override fun resume(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
    ): RentalResponse.Detail = RentalResponse.Detail.from(pauseService.resume(memberId, rentalId))
}
