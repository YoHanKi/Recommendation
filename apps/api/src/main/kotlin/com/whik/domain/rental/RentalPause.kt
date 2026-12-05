package com.whik.domain.rental

import com.whik.domain.pricing.PauseWindow
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 대여의 일시정지 구간. 닫히지 않았으면(endedAt null) 지금도 정지 중이다 */
@Entity
@Table(name = "rental_pauses")
class RentalPause private constructor(
    rentalId: Long,
    startedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var rentalId: Long = rentalId
        protected set

    @Column(nullable = false, updatable = false)
    var startedAt: Instant = startedAt
        protected set

    var endedAt: Instant? = null
        protected set

    fun end(at: Instant) {
        if (endedAt == null) endedAt = at
    }

    /** 요금 계산용 구간. 아직 열려 있으면 [until]까지로 본다 */
    fun window(until: Instant): PauseWindow = PauseWindow(startedAt, endedAt ?: until)

    companion object {
        fun start(
            rentalId: Long,
            at: Instant,
        ): RentalPause = RentalPause(rentalId, at)
    }
}
