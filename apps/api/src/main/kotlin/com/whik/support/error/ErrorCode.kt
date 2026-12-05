package com.whik.support.error

import org.springframework.http.HttpStatus

/**
 * 비즈니스 오류 목록. 메시지는 이용자에게 그대로 보여도 되는 문장만 쓴다 (개인정보를 넣지 않는다).
 */
enum class ErrorCode(
    val status: HttpStatus,
    val message: String,
) {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다"),
    MEMBER_ID_HEADER_MISSING(HttpStatus.UNAUTHORIZED, "회원 정보가 없습니다"),
}
