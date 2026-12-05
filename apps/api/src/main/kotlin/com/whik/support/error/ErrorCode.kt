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

    // 회원·본인인증
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다"),
    IDENTITY_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST, "본인인증 결과를 확인할 수 없습니다"),
    REQUIRED_TERMS_NOT_AGREED(HttpStatus.BAD_REQUEST, "필수 약관에 동의해야 합니다"),
    UNDER_AGE(HttpStatus.FORBIDDEN, "가입 가능한 나이가 아닙니다"),
    ALREADY_JOINED(HttpStatus.CONFLICT, "이미 가입한 회원입니다"),
    UNIQUE_ID_CONSENT_REQUIRED(HttpStatus.BAD_REQUEST, "고유식별정보 처리에 동의해야 운전면허를 등록할 수 있습니다"),
}
