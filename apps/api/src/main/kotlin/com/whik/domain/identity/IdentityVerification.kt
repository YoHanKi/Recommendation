package com.whik.domain.identity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate

/**
 * 회원의 본인인증 결과. 개인정보 필드는 infrastructure의 컨버터가 암호화해 저장한다.
 * 엔티티 프로퍼티는 `protected set`이다 (kotlin-allopen이 엔티티를 open으로 만들어 private set을 쓸 수 없다).
 */
@Entity
@Table(name = "identity_verifications")
class IdentityVerification private constructor(
    memberId: Long,
    ci: ConnectingInfo,
    ciIndex: String,
    name: PersonName,
    birthDate: BirthDate,
    phone: PhoneNumber,
    phoneIndex: String,
    provider: String,
    verifiedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var memberId: Long = memberId
        protected set

    @Column(nullable = false)
    var ci: ConnectingInfo = ci
        protected set

    @Column(nullable = false)
    var ciIndex: String = ciIndex
        protected set

    @Column(nullable = false)
    var name: PersonName = name
        protected set

    @Column(nullable = false)
    var birthDate: BirthDate = birthDate
        protected set

    @Column(nullable = false)
    var phone: PhoneNumber = phone
        protected set

    @Column(nullable = false)
    var phoneIndex: String = phoneIndex
        protected set

    @Column(nullable = false)
    var provider: String = provider
        protected set

    @Column(nullable = false)
    var verifiedAt: Instant = verifiedAt
        protected set

    fun ageAt(date: LocalDate): Int = birthDate.ageAt(date)

    companion object {
        fun of(
            memberId: Long,
            verified: VerifiedIdentity,
            indexer: IdentityIndexer,
            verifiedAt: Instant,
        ): IdentityVerification =
            IdentityVerification(
                memberId = memberId,
                ci = verified.ci,
                ciIndex = indexer.indexOf(verified.ci),
                name = verified.name,
                birthDate = verified.birthDate,
                phone = verified.phone,
                phoneIndex = indexer.indexOf(verified.phone),
                provider = verified.provider,
                verifiedAt = verifiedAt,
            )
    }
}
