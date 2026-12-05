package com.whik.domain.penalty

enum class PenaltyFeeStatus {
    /** 청구할 금액 없음 */
    NONE,

    /** 청구할 금액이 있고 아직 청구하지 않았다 (결제 작업 때 청구 연결) */
    UNBILLED,
}
