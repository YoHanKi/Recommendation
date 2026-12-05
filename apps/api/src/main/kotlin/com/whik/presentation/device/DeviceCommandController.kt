package com.whik.presentation.device

import com.whik.application.command.DeviceCommandService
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
@RequestMapping("/api/v1/devices/{deviceId}/commands")
class DeviceCommandController(
    private val commandService: DeviceCommandService,
) : DeviceCommandApiSpec {
    @GetMapping
    override fun commands(
        @PathVariable deviceId: Long,
    ): List<DeviceResponse.Command> = commandService.deliver(deviceId).map(DeviceResponse.Command::from)

    @PostMapping("/{commandId}/ack")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun acknowledge(
        @PathVariable deviceId: Long,
        @PathVariable commandId: Long,
        @Valid @RequestBody request: DeviceRequest.Ack,
    ) = commandService.acknowledge(deviceId, commandId, request.success!!)
}
