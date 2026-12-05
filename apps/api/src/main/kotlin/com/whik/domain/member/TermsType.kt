package com.whik.domain.member

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

/**
 * @property requiredForJoin 가입에 필요한 약관인가
 */
enum class TermsType(
    val requiredForJoin: Boolean,
    val currentVersion: String,
) {
    SERVICE(true, "2026-12-01"),
    PRIVACY_COLLECTION(true, "2026-12-01"),
    LOCATION_BASED_SERVICE(true, "2026-12-01"),

    /** 고유식별정보(운전면허번호) 처리 동의. 가입이 아니라 면허 등록 때 받는다 (개인정보보호법 제24조). */
    UNIQUE_ID_PROCESSING(false, "2026-12-01"),
    MARKETING(false, "2026-12-01"),
    ;

    companion object {
        val REQUIRED_FOR_JOIN: Set<TermsType> = entries.filter { it.requiredForJoin }.toSet()

        fun parseAll(names: Collection<String>): Set<TermsType> =
            names.mapTo(mutableSetOf()) { name ->
                entries.find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 약관 종류")
            }
    }
}
