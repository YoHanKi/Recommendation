package com.whik.presentation.device

import com.whik.application.device.DeviceService
import com.whik.application.device.LocationReportService
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/devices")
class DeviceController(
    private val deviceService: DeviceService,
    private val locationReportService: LocationReportService,
) : DeviceApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun register(
        @Valid @RequestBody request: DeviceRequest.Register,
    ): DeviceResponse.Detail = DeviceResponse.Detail.from(deviceService.register(request.toCommand()))

    /** 쿼리 파라미터(lat, lng, radius)를 객체로 받는다. 파라미터에 제약을 직접 달면 스펙 인터페이스에도 같은 제약을 둬야 한다 (Bean Validation 규칙) */
    @GetMapping("/nearby")
    override fun nearby(
        @Valid @ModelAttribute request: DeviceRequest.Nearby,
    ): List<DeviceResponse.Nearby> = deviceService.findNearby(request.lat!!, request.lng!!, request.radius).map(DeviceResponse.Nearby::from)

    @PostMapping("/{deviceId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun report(
        @PathVariable deviceId: Long,
        @Valid @RequestBody request: DeviceRequest.ReportLocation,
    ) = locationReportService.report(deviceId, request.toCommand())
}
