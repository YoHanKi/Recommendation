package com.whik.domain.payment

enum class PgTransactionType {
    APPROVAL,
    CANCEL,

    /** 승인됐지만 우리 쪽에서 받아들일 수 없어(금액 불일치 등) 바로 취소하는 요청 */
    NET_CANCEL,
}
