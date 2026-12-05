package com.whik.domain.command

enum class CommandType {
    UNLOCK,
    LOCK,
    SET_SPEED_LIMIT,

    /** 경고음·화면 경고 (운행 금지 구역 진입) */
    WARN,
}
