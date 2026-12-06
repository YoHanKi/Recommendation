package com.whik.domain.payment

/** 결과 모름 취소를 조회한 뒤 [Payment.applyCancelInquiryResult]가 내린 판단 */
enum class CancelInquiryOutcome {
    /** PG에 반영돼 있어 취소 성공으로 확정했다 */
    CONFIRMED,

    /** PG에 반영되지 않아 예약한 잔액을 되돌렸다 */
    RESTORED,

    /** 판단할 수 없어 그대로 두었다. 다음 대사 때 다시 조회한다 */
    UNRESOLVED,

    /** 판단할 수 없는 채로 [Payment.MANUAL_CHECK_AFTER]가 지났다. 사람이 확인해야 한다 */
    NEEDS_MANUAL_CHECK,

    /** 그사이 다른 곳에서 결과가 확정됐다. 아무것도 하지 않았다 */
    ALREADY_SETTLED,
}
