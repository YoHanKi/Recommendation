package com.whik.domain.payment

/**
 * ```
 * READY → IN_PROGRESS → APPROVED → PARTIAL_CANCELED → CANCELED
 *                     → FAILED → (재결제) READY
 *                     → UNKNOWN → (대사) APPROVED | FAILED
 *                     → READY   (요청을 보내지 못함, 다시 시도)
 * ```
 */
enum class PaymentStatus {
    READY,
    IN_PROGRESS,
    APPROVED,
    FAILED,
    UNKNOWN,
    PARTIAL_CANCELED,
    CANCELED,
}
