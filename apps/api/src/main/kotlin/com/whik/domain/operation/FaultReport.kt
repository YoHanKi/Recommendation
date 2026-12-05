package com.whik.domain.operation

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 고장 신고. 같은 기기에 여러 번 신고돼도 모두 남기고, 수리 작업은 하나만 만든다.
 * 설명은 자유 입력이라 개인정보가 들어올 수 있다. 응답·로그에 내보내지 않는다.
 */
@Entity
@Table(name = "fault_reports")
class FaultReport private constructor(
    deviceId: Long,
    reporterId: Long,
    rentalId: Long?,
    category: FaultCategory,
    description: String?,
    createdAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Column(nullable = false, updatable = false)
    var reporterId: Long = reporterId
        protected set

    @Column(updatable = false)
    var rentalId: Long? = rentalId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var category: FaultCategory = category
        protected set

    @Column(updatable = false)
    var description: String? = description
        protected set

    @Column(nullable = false, updatable = false)
    var createdAt: Instant = createdAt
        protected set

    override fun toString(): String = "FaultReport(id=$id, deviceId=$deviceId, category=$category)"

    companion object {
        fun of(
            deviceId: Long,
            reporterId: Long,
            rentalId: Long?,
            category: FaultCategory,
            description: String?,
            at: Instant,
        ): FaultReport = FaultReport(deviceId, reporterId, rentalId, category, description?.take(500), at)
    }
}
