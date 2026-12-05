package com.whik.infrastructure.pricing

import com.whik.domain.pricing.FarePolicy
import com.whik.domain.pricing.FarePolicyRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class FarePolicyRepositoryAdapter(
    private val jpa: FarePolicyJpaRepository,
) : FarePolicyRepository {
    override fun findById(id: Long): FarePolicy? = jpa.findById(id).orElse(null)

    override fun findEffectiveAt(at: Instant): FarePolicy? = jpa.findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(at)
}
