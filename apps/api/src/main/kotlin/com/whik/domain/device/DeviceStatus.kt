package com.whik.domain.device

enum class DeviceStatus {
    AVAILABLE,

    /** 예약됨: 예약한 회원만 빌릴 수 있다 */
    RESERVED,
    IN_USE,
    LOW_BATTERY,
    MAINTENANCE,
    LOST,
}
