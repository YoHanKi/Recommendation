package com.whik.presentation.rental

import com.whik.application.rental.ReservationService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/reservations")
class ReservationController(
    private val reservationService: ReservationService,
) : ReservationApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun reserve(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: RentalRequest.Reserve,
    ): RentalResponse.Reservation = RentalResponse.Reservation.from(reservationService.reserve(memberId, request.deviceId!!))

    @DeleteMapping("/{reservationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun cancel(
        @CurrentMemberId memberId: Long,
        @PathVariable reservationId: Long,
    ) = reservationService.cancel(memberId, reservationId)
}
