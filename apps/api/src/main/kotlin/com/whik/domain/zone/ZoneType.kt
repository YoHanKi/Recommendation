package com.whik.domain.zone

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException

enum class ZoneType {
    /** 운영 구역. 이 안에서만 반납할 수 있다 */
    OPERATION_AREA,

    /** 주차 금지 구역 (지하철역 출입구, 횡단보도, 점자블록 등). 반납할 수 없다 */
    NO_PARKING,

    /** 감속 구역. 기기 최고 속도를 제한한다 (감속 명령은 기기 명령 기능에서) */
    SLOW_DOWN,

    /** 운행 금지 구역. 진입 시 경고 (기기 명령 기능에서) */
    NO_RIDING,
    ;

    companion object {
        fun parse(name: String): ZoneType = entries.find { it.name == name } ?: throw WhikException(ErrorCode.INVALID_REQUEST, "알 수 없는 구역 종류")
    }
}
