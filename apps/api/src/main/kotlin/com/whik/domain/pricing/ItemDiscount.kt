package com.whik.domain.pricing

/**
 * 항목별로 이미 깎은 금액 (이용권 혜택). 다음 할인(쿠폰)이 같은 항목을 두 번 깎지 않게 넘긴다.
 * 예: 이용권으로 잠금 해제가 무료면 "잠금 해제 무료" 쿠폰은 깎을 것이 없다.
 */
data class ItemDiscount(
    val unlock: Long,
    val ride: Long,
) {
    val total: Long get() = unlock + ride

    companion object {
        val NONE = ItemDiscount(0, 0)
    }
}
