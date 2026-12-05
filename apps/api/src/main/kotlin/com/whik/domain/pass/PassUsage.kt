package com.whik.domain.pass

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDate

/** 이용권의 하루 무료 분 사용량 (서비스 시간대 날짜). (이용권, 날짜) unique */
@Entity
@Table(name = "pass_usages")
class PassUsage private constructor(
    memberPassId: Long,
    usageDate: LocalDate,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberPassId: Long = memberPassId
        protected set

    @Column(nullable = false, updatable = false)
    var usageDate: LocalDate = usageDate
        protected set

    @Column(nullable = false)
    var freeMinutesUsed: Int = 0
        protected set

    fun use(minutes: Int) {
        require(minutes >= 0) { "음수 사용" }
        freeMinutesUsed += minutes
    }

    companion object {
        fun of(
            memberPassId: Long,
            usageDate: LocalDate,
        ): PassUsage = PassUsage(memberPassId, usageDate)
    }
}
