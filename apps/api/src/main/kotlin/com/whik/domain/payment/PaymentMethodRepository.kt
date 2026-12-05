package com.whik.domain.payment

interface PaymentMethodRepository {
    fun save(method: PaymentMethod): PaymentMethod

    fun findByIdAndMemberId(
        id: Long,
        memberId: Long,
    ): PaymentMethod?

    /** 결제에 쓸 카드: 가장 최근에 등록한 사용 중인 카드 */
    fun findLatestActive(memberId: Long): PaymentMethod?

    fun findActiveByMemberId(memberId: Long): List<PaymentMethod>
}
