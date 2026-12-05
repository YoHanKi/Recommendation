package com.whik.presentation.zone

import com.whik.application.zone.ZoneService
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/zones")
class ZoneController(
    private val zoneService: ZoneService,
) : ZoneApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun register(
        @Valid @RequestBody request: ZoneRequest.Register,
    ): ZoneResponse.Detail = ZoneResponse.Detail.from(zoneService.register(request.toCommand()))

    @DeleteMapping("/{zoneId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun deactivate(
        @PathVariable zoneId: Long,
    ) = zoneService.deactivate(zoneId)

    @GetMapping
    override fun findInViewport(
        @Valid @ModelAttribute request: ZoneRequest.Viewport,
    ): List<ZoneResponse.Detail> =
        zoneService.findInViewport(request.minLat!!, request.maxLat!!, request.minLng!!, request.maxLng!!).map(ZoneResponse.Detail::from)

    @GetMapping("/return-check")
    override fun checkReturn(
        @Valid @ModelAttribute request: ZoneRequest.ReturnCheck,
    ): ZoneResponse.ReturnCheck = ZoneResponse.ReturnCheck.from(zoneService.checkReturn(request.lat!!, request.lng!!))
}
