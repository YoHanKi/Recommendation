package com.whik.domain.operation

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

enum class FaultCategory {
    BRAKE,
    TIRE,
    BATTERY,
    LOCK,
    THROTTLE,
    OTHER,
    ;

    companion object {
        fun parse(name: String): FaultCategory = entries.find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 고장 분류")
    }
}
