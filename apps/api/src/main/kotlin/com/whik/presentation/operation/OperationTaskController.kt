package com.whik.presentation.operation

import com.whik.application.operation.TaskService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/operation-tasks")
class OperationTaskController(
    private val taskService: TaskService,
) : OperationTaskApiSpec {
    @GetMapping
    override fun openTasks(
        @Valid @ModelAttribute request: OperationRequest.TaskQuery,
    ): List<OperationResponse.Task> = taskService.openTasks(request.lat, request.lng).map(OperationResponse.Task::from)

    @PostMapping("/{taskId}/assign")
    override fun assign(
        @PathVariable taskId: Long,
        @Valid @RequestBody request: OperationRequest.Assign,
    ): OperationResponse.Task = OperationResponse.Task.from(taskService.assign(taskId, request.operatorId!!))

    @PostMapping("/{taskId}/complete")
    override fun complete(
        @PathVariable taskId: Long,
        @Valid @RequestBody request: OperationRequest.Complete,
    ): OperationResponse.Task = OperationResponse.Task.from(taskService.complete(taskId, request.toCommand()))
}
