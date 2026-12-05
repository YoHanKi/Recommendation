package com.whik.application.pass

/** 이용권 유스케이스 입력 */
class PassCommand private constructor() {
    data class CreateProduct(
        val name: String,
        val durationDays: Int,
        val freeUnlock: Boolean,
        val dailyFreeMinutes: Int,
        val price: Long,
    )
}
