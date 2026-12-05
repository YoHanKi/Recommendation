package com.whik.domain.promotion

enum class IssueType {
    /** 가입하면 자동 발급 (첫 이용 쿠폰 등) */
    WELCOME,

    /** 이용자가 코드를 입력해 받는다 */
    CODE,

    /** 초대한 사람에게 주는 보상 (피초대자의 첫 대여 반납 때) */
    REFERRAL_REWARD,
}
