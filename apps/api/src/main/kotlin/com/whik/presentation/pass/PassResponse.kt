package com.whik.presentation.pass

import com.whik.application.pass.PassResult
import java.time.Instant

/** 이용권 API 응답 */
class PassResponse private constructor() {
    data class Product(
        val productId: Long,
        val name: String,
        val durationDays: Int,
        val freeUnlock: Boolean,
        val dailyFreeMinutes: Int,
        val price: Long,
    ) {
        companion object {
            fun from(r: PassResult.Product): Product = Product(r.productId, r.name, r.durationDays, r.freeUnlock, r.dailyFreeMinutes, r.price)
        }
    }

    data class MemberPass(
        val memberPassId: Long,
        val productId: Long,
        val name: String,
        val freeUnlock: Boolean,
        val dailyFreeMinutes: Int,
        val startsAt: Instant,
        val endsAt: Instant,
        val valid: Boolean,
    ) {
        companion object {
            fun from(r: PassResult.MemberPass): MemberPass =
                MemberPass(r.memberPassId, r.productId, r.name, r.freeUnlock, r.dailyFreeMinutes, r.startsAt, r.endsAt, r.valid)
        }
    }
}
