package com.whik.domain.promotion

interface CouponRepository {
    fun save(coupon: Coupon): Coupon

    fun findById(id: Long): Coupon?

    fun findByRentalIdAndStatus(
        rentalId: Long,
        status: CouponStatus,
    ): Coupon?

    fun countByPolicyIdAndMemberId(
        policyId: Long,
        memberId: Long,
    ): Int

    /** 회원의 쿠폰, 최근 발급순 */
    fun findByMemberId(memberId: Long): List<Coupon>
}
