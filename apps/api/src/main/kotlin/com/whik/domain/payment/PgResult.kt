package com.whik.domain.payment

/**
 * PG 요청 한 번의 결과. 결제에서는 "실패"를 셋으로 나눠야 다음 행동이 정해진다.
 */
sealed interface PgResult<out T> {
    /** PG가 처리했다. */
    data class Success<T>(val value: T) : PgResult<T>

    /** PG가 거절했다 (한도 초과, 정지 카드 등). 결과가 확정됐으므로 같은 요청을 다시 보내지 않는다. */
    data class Declined(val code: String, val message: String) : PgResult<Nothing>

    /** 요청이 PG에 도착했을 수 있지만 결과를 모른다 (응답 시간 초과, PG 5xx, 응답 위변조 의심). 조회로 상태를 맞춘다. */
    data class Unknown(val reason: String) : PgResult<Nothing>

    /** 요청을 보내지 않았다 (서킷 열림, 연결 실패). 보내지 않았으므로 다시 시도해도 안전하다. */
    data class NotSent(val reason: String) : PgResult<Nothing>
}
