package com.whik.domain.identity

import java.time.LocalDate
import java.time.Period

// 본인인증으로 받는 개인정보 값 객체. 모두 암호화해 저장한다 (기능 MVP 설계 4장 분류표).
// toString()은 마스킹 값을 돌려준다. data class의 기본 toString()은 모든 필드를 출력하므로 반드시 덮어쓴다.

/** 연계정보(CI). 본인확인기관이 주는 사람별 고유 값(88자). 화면에 노출하지 않는다. */
data class ConnectingInfo(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "CI가 비어 있다" }
    }

    override fun toString(): String = "ConnectingInfo(****)"
}

data class PersonName(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "이름이 비어 있다" }
    }

    /** 홍길동 → 홍*동, 홍길 → 홍*, 남궁민수 → 남**수 */
    fun masked(): String =
        when (value.length) {
            1 -> "*"
            2 -> value.first() + "*"
            else -> value.first() + "*".repeat(value.length - 2) + value.last()
        }

    override fun toString(): String = "PersonName(${masked()})"
}

/** 노출하지 않고 나이 판단에만 쓴다. */
data class BirthDate(
    val value: LocalDate,
) {
    /** 만 나이 */
    fun ageAt(date: LocalDate): Int = Period.between(value, date).years

    override fun toString(): String = "BirthDate(****)"
}

/** 운전면허번호. 고유식별정보라 암호화가 법정 의무다. 숫자 12자리만 저장한다 (11-23-123456-78 → 112312345678). */
data class LicenseNumber(
    val value: String,
) {
    init {
        require(PATTERN.matches(value)) { "운전면허번호 형식이 아니다" }
    }

    /** **-**-******-78 */
    fun masked(): String = "**-**-******-${value.takeLast(2)}"

    override fun toString(): String = "LicenseNumber(${masked()})"

    companion object {
        private val PATTERN = Regex("^\\d{12}$")

        fun of(raw: String): LicenseNumber = LicenseNumber(raw.filter(Char::isDigit))
    }
}

/** 숫자만 저장한다 (01012345678). */
data class PhoneNumber(
    val value: String,
) {
    init {
        require(PATTERN.matches(value)) { "휴대폰 번호 형식이 아니다" }
    }

    /** 010-****-5678 */
    fun masked(): String = "${value.take(3)}-****-${value.takeLast(4)}"

    override fun toString(): String = "PhoneNumber(${masked()})"

    companion object {
        private val PATTERN = Regex("^01[016789]\\d{7,8}$")

        fun of(raw: String): PhoneNumber = PhoneNumber(raw.filter(Char::isDigit))
    }
}
