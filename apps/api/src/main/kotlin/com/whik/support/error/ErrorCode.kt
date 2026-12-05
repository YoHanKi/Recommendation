package com.whik.support.error

import org.springframework.http.HttpStatus

/**
 * 비즈니스 오류 목록. 메시지는 이용자에게 그대로 보여도 되는 문장만 쓴다 (개인정보를 넣지 않는다).
 */
enum class ErrorCode(
    val status: HttpStatus,
    val message: String,
) {
    // 공통
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다"),
    MEMBER_ID_HEADER_MISSING(HttpStatus.UNAUTHORIZED, "회원 정보가 없습니다"),
    DUPLICATE_REQUEST(HttpStatus.CONFLICT, "이미 처리된 요청입니다"),
    CONCURRENT_UPDATE(HttpStatus.CONFLICT, "다른 요청이 먼저 처리했습니다. 상태를 다시 확인해 주세요"),

    // 회원·본인인증
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다"),
    IDENTITY_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST, "본인인증 결과를 확인할 수 없습니다"),
    REQUIRED_TERMS_NOT_AGREED(HttpStatus.BAD_REQUEST, "필수 약관에 동의해야 합니다"),
    UNDER_AGE(HttpStatus.FORBIDDEN, "가입 가능한 나이가 아닙니다"),
    ALREADY_JOINED(HttpStatus.CONFLICT, "이미 가입한 회원입니다"),
    REJOIN_RESTRICTED(HttpStatus.CONFLICT, "탈퇴 후 30일 동안은 다시 가입할 수 없습니다"),
    WITHDRAWAL_BLOCKED(HttpStatus.CONFLICT, "이용 중이거나 결제가 끝나지 않은 대여가 있어 탈퇴할 수 없습니다"),
    UNIQUE_ID_CONSENT_REQUIRED(HttpStatus.BAD_REQUEST, "고유식별정보 처리에 동의해야 운전면허를 등록할 수 있습니다"),

    // 기기
    DEVICE_NOT_FOUND(HttpStatus.NOT_FOUND, "기기를 찾을 수 없습니다"),
    DEVICE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "이미 등록된 기기입니다"),
    DEVICE_NOT_RENTABLE(HttpStatus.CONFLICT, "지금 대여할 수 없는 기기입니다"),

    // 대여
    MEMBER_NOT_ACTIVE(HttpStatus.FORBIDDEN, "이용할 수 없는 회원입니다"),
    MEMBER_SUSPENDED(HttpStatus.FORBIDDEN, "이용 정지 중입니다"),
    LICENSE_REQUIRED(HttpStatus.FORBIDDEN, "유효한 운전면허를 등록해야 합니다"),
    PAYMENT_METHOD_REQUIRED(HttpStatus.FORBIDDEN, "결제 카드를 등록해야 합니다"),
    UNPAID_RENTAL_EXISTS(HttpStatus.FORBIDDEN, "미납 요금을 먼저 결제해야 합니다"),
    ACTIVE_RENTAL_EXISTS(HttpStatus.CONFLICT, "이미 이용 중인 대여가 있습니다"),
    RENTAL_NOT_FOUND(HttpStatus.NOT_FOUND, "대여를 찾을 수 없습니다"),
    RENTAL_NOT_ACTIVE(HttpStatus.CONFLICT, "이용 중인 대여가 아닙니다"),
    RENTAL_NOT_PAUSED(HttpStatus.CONFLICT, "일시정지 중인 대여가 아닙니다"),
    RESERVATION_EXISTS(HttpStatus.CONFLICT, "이미 예약한 기기가 있습니다. 예약을 취소하고 다시 시도해 주세요"),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "예약을 찾을 수 없습니다"),
    FARE_POLICY_NOT_FOUND(HttpStatus.INTERNAL_SERVER_ERROR, "요금 정책을 찾을 수 없습니다"),

    // 기기 명령
    COMMAND_NOT_FOUND(HttpStatus.NOT_FOUND, "명령을 찾을 수 없습니다"),
    COMMAND_EXPIRED(HttpStatus.CONFLICT, "응답 시간이 지난 명령입니다"),

    // 운영 작업·고장 신고
    TASK_NOT_FOUND(HttpStatus.NOT_FOUND, "작업을 찾을 수 없습니다"),
    TASK_NOT_ASSIGNABLE(HttpStatus.CONFLICT, "이미 다른 운영자가 맡았거나 끝난 작업입니다"),
    TASK_NOT_ASSIGNED_TO_OPERATOR(HttpStatus.CONFLICT, "맡은 작업이 아닙니다"),
    RELOCATION_POSITION_REQUIRED(HttpStatus.BAD_REQUEST, "재배치 작업은 옮긴 위치가 필요합니다"),

    // 지오펜스
    ZONE_NOT_FOUND(HttpStatus.NOT_FOUND, "구역을 찾을 수 없습니다"),
    RETURN_OUTSIDE_SERVICE_AREA(HttpStatus.CONFLICT, "운영 구역 밖에서는 반납할 수 없습니다"),
    RETURN_IN_NO_PARKING_ZONE(HttpStatus.CONFLICT, "주차 금지 구역에서는 반납할 수 없습니다"),

    // 쿠폰·초대
    COUPON_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "쿠폰 코드를 찾을 수 없습니다"),
    COUPON_NOT_FOUND(HttpStatus.NOT_FOUND, "쿠폰을 찾을 수 없습니다"),
    COUPON_NOT_ISSUABLE(HttpStatus.CONFLICT, "지금 받을 수 없는 쿠폰입니다"),
    COUPON_ISSUE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "이미 받은 쿠폰입니다"),
    COUPON_SOLD_OUT(HttpStatus.CONFLICT, "준비된 쿠폰이 모두 소진되었습니다"),
    COUPON_NOT_USABLE(HttpStatus.CONFLICT, "사용할 수 없는 쿠폰입니다 (만료, 사용함, 다른 대여에 사용 중)"),
    INVALID_REFERRAL_CODE(HttpStatus.BAD_REQUEST, "초대 코드를 확인해 주세요"),

    // 이용권
    PASS_PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND, "이용권 상품을 찾을 수 없습니다"),
    PASS_ALREADY_ACTIVE(HttpStatus.CONFLICT, "이미 사용 중인 이용권이 있습니다"),

    // 카드·PG
    PAYMENT_METHOD_REGISTRATION_NOT_FOUND(HttpStatus.NOT_FOUND, "카드 등록 요청을 찾을 수 없습니다"),
    PAYMENT_METHOD_NOT_FOUND(HttpStatus.NOT_FOUND, "카드를 찾을 수 없습니다"),
    PG_DECLINED(HttpStatus.UNPROCESSABLE_CONTENT, "결제사가 요청을 거절했습니다"),
    PG_RESULT_UNKNOWN(HttpStatus.SERVICE_UNAVAILABLE, "결제사 처리 결과를 확인하지 못했습니다. 잠시 후 다시 확인해 주세요"),
    PG_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "결제사에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요"),

    // 결제
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "결제를 찾을 수 없습니다"),
    PAYMENT_NOT_RETRYABLE(HttpStatus.CONFLICT, "다시 결제할 수 있는 상태가 아닙니다"),
    PAYMENT_NOT_CANCELABLE(HttpStatus.CONFLICT, "취소할 수 있는 상태가 아닙니다"),
    CANCEL_AMOUNT_EXCEEDED(HttpStatus.BAD_REQUEST, "취소 금액이 남은 결제 금액을 넘습니다"),
}
