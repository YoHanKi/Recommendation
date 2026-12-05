package com.whik.infrastructure.promotion

import com.whik.domain.promotion.CouponPolicy
import com.whik.domain.promotion.IssueType
import org.springframework.data.jpa.repository.JpaRepository

interface CouponPolicyJpaRepository : JpaRepository<CouponPolicy, Long> {
    fun findByCode(code: String): CouponPolicy?

    fun findByIssueTypeAndActiveTrueOrderByIdAsc(issueType: IssueType): List<CouponPolicy>
}
