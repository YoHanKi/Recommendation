package com.whik.presentation.penalty

import com.whik.application.penalty.PenaltyService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
class PenaltyController(
    private val penaltyService: PenaltyService,
) : PenaltyApiSpec {
    @PostMapping("/api/v1/penalties")
    @ResponseStatus(HttpStatus.CREATED)
    override fun issue(
        @Valid @RequestBody request: PenaltyRequest.Issue,
    ): PenaltyResponse.Issued = PenaltyResponse.Issued.from(penaltyService.issue(request.toCommand()))

    @GetMapping("/api/v1/members/me/penalties")
    override fun myPenalties(
        @CurrentMemberId memberId: Long,
    ): List<PenaltyResponse.Detail> = penaltyService.myPenalties(memberId).map(PenaltyResponse.Detail::from)

    @PostMapping("/api/v1/members/{memberId}/suspension")
    override fun suspend(
        @PathVariable memberId: Long,
        @Valid @RequestBody request: PenaltyRequest.Suspend,
    ): PenaltyResponse.Suspension = PenaltyResponse.Suspension.from(penaltyService.suspend(memberId, request.days!!))

    @DeleteMapping("/api/v1/members/{memberId}/suspension")
    override fun lift(
        @PathVariable memberId: Long,
    ): PenaltyResponse.Suspension = PenaltyResponse.Suspension.from(penaltyService.lift(memberId))
}
