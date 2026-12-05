package com.whik.domain.promotion

interface CouponPolicyRepository {
    fun save(policy: CouponPolicy): CouponPolicy

    fun findById(id: Long): CouponPolicy?

    fun findByIds(ids: Collection<Long>): List<CouponPolicy>

    fun findByCode(code: String): CouponPolicy?

    /** 활성 정책 중 발급 방식이 [issueType]인 것 (발급 기간은 발급할 때 정책이 다시 확인한다) */
    fun findActiveByIssueType(issueType: IssueType): List<CouponPolicy>
}
