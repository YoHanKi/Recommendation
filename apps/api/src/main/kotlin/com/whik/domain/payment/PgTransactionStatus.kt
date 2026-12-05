package com.whik.domain.payment

enum class PgTransactionStatus {
    /** 보내기 전에 기록했다. 이 상태로 남아 있으면 보냈는지조차 모른다 */
    REQUESTED,
    SUCCEEDED,
    DECLINED,
    UNKNOWN,
    NOT_SENT,
}
