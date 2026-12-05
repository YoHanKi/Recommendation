package com.whik.domain.penalty

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

enum class PenaltyType {
    /** 주차 금지 위치에 세움 (반납 사진·민원 확인) */
    PARKING_VIOLATION,

    /** 지자체 견인 */
    TOWED,

    /** 운행 금지 구역 주행 */
    NO_RIDING_ZONE,
    OTHER,
    ;

    companion object {
        fun parse(name: String): PenaltyType = entries.find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 위반 종류")
    }
}
