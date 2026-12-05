package com.whik.domain.rental

enum class RentalEndReason {
    /** 이용자가 반납했다 */
    RETURNED,

    /** 대여 중 고장 신고로 끝났다. 요금을 받지 않는다 (기획서 5.2) */
    FAULT,
}
