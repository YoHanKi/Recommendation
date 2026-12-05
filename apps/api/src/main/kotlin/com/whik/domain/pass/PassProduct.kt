package com.whik.domain.pass

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 이용권 상품 (기획서 5.3 30일 패스: 매일 잠금 해제 무료 + 하루 N분 주행 무료) */
@Entity
@Table(name = "pass_products")
class PassProduct private constructor(
    name: String,
    durationDays: Int,
    freeUnlock: Boolean,
    dailyFreeMinutes: Int,
    price: Long,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false)
    var name: String = name
        protected set

    @Column(nullable = false, updatable = false)
    var durationDays: Int = durationDays
        protected set

    @Column(nullable = false, updatable = false)
    var freeUnlock: Boolean = freeUnlock
        protected set

    @Column(nullable = false, updatable = false)
    var dailyFreeMinutes: Int = dailyFreeMinutes
        protected set

    /** 판매가. 구매는 결제 작업 때 연결한다 */
    @Column(nullable = false)
    var price: Long = price
        protected set

    @Column(nullable = false)
    var active: Boolean = true
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    companion object {
        fun create(
            name: String,
            durationDays: Int,
            freeUnlock: Boolean,
            dailyFreeMinutes: Int,
            price: Long,
            at: Instant,
        ): PassProduct {
            if (name.isBlank() || durationDays <= 0 || dailyFreeMinutes < 0 || price < 0) throw WhikException(ErrorCode.INVALID_REQUEST, "이용권 값이 잘못됐다")
            if (!freeUnlock && dailyFreeMinutes == 0) throw WhikException(ErrorCode.INVALID_REQUEST, "혜택이 없는 이용권이다")
            return PassProduct(name, durationDays, freeUnlock, dailyFreeMinutes, price, at)
        }
    }
}
