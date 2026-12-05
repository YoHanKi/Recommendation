package com.whik.application.penalty

/** 패널티 유스케이스 입력 */
class PenaltyCommand private constructor() {
    /** @property type 위반 종류 이름. 도메인 enum으로 바꾸는 일은 서비스가 한다 */
    data class Issue(
        val rentalId: Long,
        val type: String,
        val feeAmount: Long,
        val note: String?,
    )
}
