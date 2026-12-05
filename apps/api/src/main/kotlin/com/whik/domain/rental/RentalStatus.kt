package com.whik.domain.rental

enum class RentalStatus {
    /** 잠금 해제 명령을 보냈고 기기 응답을 기다린다 */
    UNLOCKING,
    ACTIVE,
    ENDED,
    PAID,
    PAYMENT_FAILED,

    /** 잠금 해제 실패·응답 없음. 요금 없음 */
    CANCELED,
    ;

    companion object {
        /** 진행 중인 대여 (회원당 하나) */
        val IN_PROGRESS: Set<RentalStatus> = setOf(UNLOCKING, ACTIVE)
    }
}
