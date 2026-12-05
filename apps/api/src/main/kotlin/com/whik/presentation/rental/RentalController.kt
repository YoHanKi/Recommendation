package com.whik.presentation.rental

import com.whik.application.rental.FaultEndService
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
@RequestMapping("/api/v1/rentals")
class RentalController(
    private val rentService: RentService,
    private val returnService: ReturnService,
    private val rentalQueryService: RentalQueryService,
    private val faultEndService: FaultEndService,
) : RentalApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun rent(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: RentalRequest.Rent,
    ): RentalResponse.Detail = RentalResponse.Detail.from(rentService.rent(memberId, request.deviceId!!, request.couponId))

    @PostMapping("/{rentalId}/return")
    override fun returnDevice(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
        @Valid @RequestBody request: RentalRequest.Return,
    ): RentalResponse.Detail =
        RentalResponse.Detail.from(returnService.returnDevice(memberId, rentalId, request.latitude!!, request.longitude!!))

    @PostMapping("/{rentalId}/fault")
    override fun reportFault(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
        @Valid @RequestBody request: RentalRequest.ReportFault,
    ): RentalResponse.Detail = RentalResponse.Detail.from(faultEndService.endByFault(memberId, rentalId, request.toCommand()))

    @GetMapping("/{rentalId}")
    override fun get(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
    ): RentalResponse.Detail = RentalResponse.Detail.from(rentalQueryService.get(memberId, rentalId))
}
