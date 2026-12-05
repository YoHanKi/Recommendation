package com.whik.presentation.device

import com.whik.application.device.DeviceService
import com.whik.application.device.LocationReportService
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/devices")
class DeviceController(
    private val deviceService: DeviceService,
    private val locationReportService: LocationReportService,
) {
    /** 관리자: 기기 등록 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun register(
        @Valid @RequestBody request: DeviceRequest.Register,
    ): DeviceResponse.Detail = DeviceResponse.Detail.from(deviceService.register(request.toCommand()))

    /** 이용자 앱: 반경 안의 대여 가능 기기 (가까운 순, 최대 50대) */
    @GetMapping("/nearby")
    fun nearby(
        @RequestParam @DecimalMin("-90") @DecimalMax("90") lat: Double,
        @RequestParam @DecimalMin("-180") @DecimalMax("180") lng: Double,
        @RequestParam(defaultValue = "500") @Min(1) @Max(MAX_RADIUS_METERS) radius: Int,
    ): List<DeviceResponse.Nearby> = deviceService.findNearby(lat, lng, radius).map(DeviceResponse.Nearby::from)

    /** 기기(시뮬레이터): 위치·배터리 보고 */
    @PostMapping("/{deviceId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun report(
        @PathVariable deviceId: Long,
        @Valid @RequestBody request: DeviceRequest.ReportLocation,
    ) = locationReportService.report(deviceId, request.toCommand())

    companion object {
        const val MAX_RADIUS_METERS = 2000L
    }
}
