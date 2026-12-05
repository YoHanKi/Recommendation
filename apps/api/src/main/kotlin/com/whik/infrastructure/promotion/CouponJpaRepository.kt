package com.whik.infrastructure.promotion

import com.whik.domain.promotion.Coupon
import com.whik.domain.promotion.CouponStatus
import org.springframework.data.jpa.repository.JpaRepository

interface CouponJpaRepository : JpaRepository<Coupon, Long> {
    fun findByRentalIdAndStatus(
        rentalId: Long,
        status: CouponStatus,
    ): Coupon?

    fun countByPolicyIdAndMemberId(
        policyId: Long,
        memberId: Long,
    ): Int

    fun findByMemberIdOrderByIssuedAtDescIdDesc(memberId: Long): List<Coupon>
}
