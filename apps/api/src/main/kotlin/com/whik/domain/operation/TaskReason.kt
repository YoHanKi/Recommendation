package com.whik.domain.operation

/** 작업이 생긴 이유 (기획서 5.6 기기 운영 기준) */
enum class TaskReason {
    FAULT_REPORT,

    /** 대여 중지(MAINTENANCE) 상태: 잠금 실패·무응답 등 */
    OUT_OF_SERVICE,

    /** 30분 이상 보고 없음 */
    NO_SIGNAL,

    /** 배터리 20% 미만 */
    LOW_BATTERY,

    /** 48시간 이상 대여 없음 */
    IDLE,
}
