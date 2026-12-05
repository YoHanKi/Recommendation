package com.whik.infrastructure.identity

import com.whik.domain.identity.WithdrawnIdentity
import com.whik.domain.identity.WithdrawnIdentityRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class WithdrawnIdentityRepositoryAdapter(
    private val jpa: WithdrawnIdentityJpaRepository,
) : WithdrawnIdentityRepository {
    override fun save(withdrawn: WithdrawnIdentity): WithdrawnIdentity = jpa.save(withdrawn)

    override fun isRestricted(
        ciIndex: String,
        at: Instant,
    ): Boolean = jpa.existsByCiIndexAndPurgeAfterAfter(ciIndex, at)

    override fun deletePurgeable(at: Instant): Int = jpa.deletePurgeable(at)
}
