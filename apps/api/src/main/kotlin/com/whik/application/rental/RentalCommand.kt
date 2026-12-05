package com.whik.application.rental

/** 대여 유스케이스 입력 */
class RentalCommand private constructor() {
    /** @property category 고장 분류 이름. 도메인 enum으로 바꾸는 일은 서비스가 한다 */
    data class ReportFault(
        val category: String,
        val description: String?,
    ) {
        override fun toString(): String = "RentalCommand.ReportFault(category=$category, description=****)"
    }
}
