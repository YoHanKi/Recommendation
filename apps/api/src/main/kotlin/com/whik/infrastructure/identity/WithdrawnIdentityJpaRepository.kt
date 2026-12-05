package com.whik.infrastructure.identity

import com.whik.domain.identity.WithdrawnIdentity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface WithdrawnIdentityJpaRepository : JpaRepository<WithdrawnIdentity, Long> {
    fun existsByCiIndexAndPurgeAfterAfter(
        ciIndex: String,
        at: Instant,
    ): Boolean

    @Modifying
    @Query("delete from WithdrawnIdentity w where w.purgeAfter <= :at")
    fun deletePurgeable(at: Instant): Int
}
