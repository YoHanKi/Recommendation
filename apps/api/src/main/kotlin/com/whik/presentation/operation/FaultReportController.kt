package com.whik.presentation.operation

import com.whik.application.operation.FaultReportService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/devices/{deviceId}/fault-reports")
class FaultReportController(
    private val faultReportService: FaultReportService,
) : FaultReportApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun report(
        @CurrentMemberId memberId: Long,
        @PathVariable deviceId: Long,
        @Valid @RequestBody request: OperationRequest.ReportFault,
    ): OperationResponse.FaultReport = OperationResponse.FaultReport.from(faultReportService.report(memberId, deviceId, request.toCommand()))
}
