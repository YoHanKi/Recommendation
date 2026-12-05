package com.whik.domain.promotion

/**
 * ```
 * AVAILABLE → RESERVED (대여 시작 때 그 대여에 묶임) → USED (반납 때 할인 적용)
 *                     → AVAILABLE (할인 0원이거나 대여가 취소됨)
 * ```
 * 만료는 상태로 바꾸지 않고 expiresAt으로 판단한다 (배치 없음).
 */
enum class CouponStatus {
    AVAILABLE,
    RESERVED,
    USED,
}
