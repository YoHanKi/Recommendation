package com.whik.domain.promotion

enum class DiscountType {
    /** 정액 할인 (discountValue = 원) */
    FIXED_AMOUNT,

    /** 정률 할인 (discountValue = %, maxDiscountAmount로 상한) */
    PERCENTAGE,

    /** 잠금 해제 요금 무료 */
    FREE_UNLOCK,

    /** 주행 N분 무료 (discountValue = 분). 야간 할증은 그대로 */
    FREE_RIDE_MINUTES,
}
