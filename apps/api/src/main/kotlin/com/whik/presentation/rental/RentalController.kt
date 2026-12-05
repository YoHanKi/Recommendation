package com.whik.presentation.rental

import com.whik.application.rental.RentService
import com.whik.application.rental.RentalQueryService
import com.whik.application.rental.ReturnService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/rentals")
class RentalController(
    private val rentService: RentService,
    private val returnService: ReturnService,
    private val rentalQueryService: RentalQueryService,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun rent(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: RentalRequest.Rent,
    ): RentalResponse.Detail = RentalResponse.Detail.from(rentService.rent(memberId, request.deviceId!!))

    /** 반납하면 요금이 확정된다. 결제는 이어서 비동기로 진행되고 결과는 대여 내역에서 확인한다. */
    @PostMapping("/{rentalId}/return")
    fun returnDevice(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
        @Valid @RequestBody request: RentalRequest.Return,
    ): RentalResponse.Detail = RentalResponse.Detail.from(returnService.returnDevice(memberId, rentalId, request.latitude!!, request.longitude!!))

    @GetMapping("/{rentalId}")
    fun get(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
    ): RentalResponse.Detail = RentalResponse.Detail.from(rentalQueryService.get(memberId, rentalId))
}
