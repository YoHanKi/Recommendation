package com.whik.support.error

/**
 * 비즈니스 예외는 이것 하나로 던진다. HTTP 상태로 바꾸는 일은 전역 예외 처리기만 한다.
 *
 * @property detail 로그용 추가 정보. 개인정보를 넣지 않는다
 */
class WhikException(
    val errorCode: ErrorCode,
    val detail: String? = null,
) : RuntimeException(detail?.let { "${errorCode.name}: $it" } ?: errorCode.name)
