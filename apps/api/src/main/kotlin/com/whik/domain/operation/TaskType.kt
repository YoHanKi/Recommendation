package com.whik.domain.operation

/**
 * 운영 작업 종류. 우선순위는 기획서 7.3: 안전 > 배터리 > 재배치 (숫자가 작을수록 먼저).
 * 수요 예측 기반 재배치(Part 2)는 아직 없다.
 */
enum class TaskType(
    val priority: Int,
) {
    /** 고장 신고 → 수거·수리 */
    REPAIR(1),

    /** 잠금 실패·무응답, 통신 끊김 → 현장 점검 */
    INSPECTION(2),
    BATTERY_SWAP(3),

    /** 장기 미대여 → 수요 있는 곳으로 옮김 */
    REBALANCE(4),
}
