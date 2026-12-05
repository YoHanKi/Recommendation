package com.whik.domain.rental

enum class RentalStatus {
    /** 잠금 해제 명령을 보냈고 기기 응답을 기다린다 */
    UNLOCKING,
    ACTIVE,

    /** 일시정지 (기기는 잠겼고 대여는 이어진다). 반납할 수 있다 */
    PAUSED,
    ENDED,
    PAID,
    PAYMENT_FAILED,

    /** 잠금 해제 실패·응답 없음. 요금 없음 */
    CANCELED,
    ;

    companion object {
        /** 진행 중인 대여 (회원당 하나) */
        val IN_PROGRESS: Set<RentalStatus> = setOf(UNLOCKING, ACTIVE, PAUSED)

        /** 끝나지 않은 대여: 진행 중이거나 결제가 끝나지 않았다 (탈퇴를 막는다) */
        val UNSETTLED: Set<RentalStatus> = setOf(UNLOCKING, ACTIVE, PAUSED, ENDED, PAYMENT_FAILED)
    }
}
