package com.whik.infrastructure.promotion

import com.whik.domain.promotion.Coupon
import com.whik.domain.promotion.CouponRepository
import com.whik.domain.promotion.CouponStatus
import org.springframework.stereotype.Repository

@Repository
class CouponRepositoryAdapter(
    private val jpa: CouponJpaRepository,
) : CouponRepository {
    override fun save(coupon: Coupon): Coupon = jpa.save(coupon)

    override fun findById(id: Long): Coupon? = jpa.findById(id).orElse(null)

    override fun findByRentalIdAndStatus(
        rentalId: Long,
        status: CouponStatus,
    ): Coupon? = jpa.findByRentalIdAndStatus(rentalId, status)

    override fun countByPolicyIdAndMemberId(
        policyId: Long,
        memberId: Long,
    ): Int = jpa.countByPolicyIdAndMemberId(policyId, memberId)

    override fun findByMemberId(memberId: Long): List<Coupon> = jpa.findByMemberIdOrderByIssuedAtDescIdDesc(memberId)
}
