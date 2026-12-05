package com.whik.domain.pricing

import java.time.Instant

interface FarePolicyRepository {
    fun findById(id: Long): FarePolicy?

    /** [at]에 시행 중인 정책: 시행 시각이 [at] 이전인 것 중 가장 최근 */
    fun findEffectiveAt(at: Instant): FarePolicy?
}
