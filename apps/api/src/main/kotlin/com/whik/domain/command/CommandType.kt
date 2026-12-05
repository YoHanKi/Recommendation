package com.whik.domain.command

enum class CommandType {
    UNLOCK,
    LOCK,
    SET_SPEED_LIMIT,

    /** 경고음·화면 경고 (운행 금지 구역 진입) */
    WARN,

    /** 일시정지 후 다시 타기 위한 잠금 해제. 대여는 요청 때 이미 ACTIVE라 결과로 대여를 바꾸지 않는다 */
    RESUME,
}
