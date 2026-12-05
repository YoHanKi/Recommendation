package com.whik.application.operation

/** 운영 유스케이스 입력 */
class OperationCommand private constructor() {
    data class ReportFault(
        val category: String,
        val description: String?,
    ) {
        override fun toString(): String = "OperationCommand.ReportFault(category=$category, description=****)"
    }

    /** @property latitude, longitude 재배치 작업에서 기기를 옮긴 위치 (다른 작업은 없어도 된다) */
    data class CompleteTask(
        val operatorId: Long,
        val latitude: Double?,
        val longitude: Double?,
    )
}
