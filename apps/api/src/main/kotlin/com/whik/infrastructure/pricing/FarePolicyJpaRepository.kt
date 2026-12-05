package com.whik.infrastructure.pricing

import com.whik.domain.pricing.FarePolicy
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface FarePolicyJpaRepository : JpaRepository<FarePolicy, Long> {
    fun findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(at: Instant): FarePolicy?
}
