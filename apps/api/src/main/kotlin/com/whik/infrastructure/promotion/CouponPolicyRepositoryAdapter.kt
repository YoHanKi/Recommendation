package com.whik.infrastructure.promotion

import com.whik.domain.promotion.CouponPolicy
import com.whik.domain.promotion.CouponPolicyRepository
import com.whik.domain.promotion.IssueType
import org.springframework.stereotype.Repository

@Repository
class CouponPolicyRepositoryAdapter(
    private val jpa: CouponPolicyJpaRepository,
) : CouponPolicyRepository {
    override fun save(policy: CouponPolicy): CouponPolicy = jpa.save(policy)

    override fun findById(id: Long): CouponPolicy? = jpa.findById(id).orElse(null)

    override fun findByIds(ids: Collection<Long>): List<CouponPolicy> = jpa.findAllById(ids)

    override fun findByCode(code: String): CouponPolicy? = jpa.findByCode(code.uppercase())

    override fun findActiveByIssueType(issueType: IssueType): List<CouponPolicy> = jpa.findByIssueTypeAndActiveTrueOrderByIdAsc(issueType)
}
