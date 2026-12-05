package com.whik.domain.command

/**
 * ```
 * PENDING → SENT (기기가 가져감) → ACKED (성공) / FAILED (기기가 실패 응답)
 *         ↘────────────────────→ EXPIRED (시간 안에 응답 없음)
 * ```
 * SENT여도 응답 전이면 다시 내려 준다 (기기가 가져간 뒤 재시작했을 수 있다).
 */
enum class CommandStatus {
    PENDING,
    SENT,
    ACKED,
    FAILED,
    EXPIRED,
    ;

    fun isOpen(): Boolean = this == PENDING || this == SENT
}
