package com.whik.application.pass

import com.whik.domain.pass.MemberPass
import com.whik.domain.pass.PassProduct
import java.time.Instant

/** 이용권 유스케이스 출력 */
class PassResult private constructor() {
    data class Product(
        val productId: Long,
        val name: String,
        val durationDays: Int,
        val freeUnlock: Boolean,
        val dailyFreeMinutes: Int,
        val price: Long,
    ) {
        companion object {
            fun from(p: PassProduct): Product = Product(p.id, p.name, p.durationDays, p.freeUnlock, p.dailyFreeMinutes, p.price)
        }
    }

    /** @property valid 지금 유효한가 */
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
            fun of(
                pass: com.whik.domain.pass.MemberPass,
                product: PassProduct,
                now: Instant,
            ): MemberPass =
                MemberPass(pass.id, product.id, product.name, product.freeUnlock, product.dailyFreeMinutes, pass.startsAt, pass.endsAt, pass.isValidAt(now))
        }
    }
}
