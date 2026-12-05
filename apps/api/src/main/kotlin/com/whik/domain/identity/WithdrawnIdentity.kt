package com.whik.domain.identity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant

/**
 * 탈퇴한 사람의 재가입 제한 기록. CI 원문은 파기하고 블라인드 인덱스(HMAC)만 [REJOIN_RESTRICTION] 동안 남긴다 (사용자 결정).
 * 기간이 지나면 보존 기한 배치가 지운다. 보관 목적·기간은 개인정보 처리방침에 밝혀야 한다.
 */
@Entity
@Table(name = "withdrawn_identities")
class WithdrawnIdentity private constructor(
    ciIndex: String,
    withdrawnAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var ciIndex: String = ciIndex
        protected set

    @Column(nullable = false, updatable = false)
    var withdrawnAt: Instant = withdrawnAt
        protected set

    @Column(nullable = false, updatable = false)
    var purgeAfter: Instant = withdrawnAt.plus(REJOIN_RESTRICTION)
        protected set

    companion object {
        /** 재가입 제한 기간 (가정값) */
        val REJOIN_RESTRICTION: Duration = Duration.ofDays(30)

        fun of(
            ciIndex: String,
            at: Instant,
        ): WithdrawnIdentity = WithdrawnIdentity(ciIndex, at)
    }
}
