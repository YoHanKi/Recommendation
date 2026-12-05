package com.whik.domain.identity

import java.time.Instant

interface WithdrawnIdentityRepository {
    fun save(withdrawn: WithdrawnIdentity): WithdrawnIdentity

    /** [at] 기준으로 아직 재가입 제한 중인가 */
    fun isRestricted(
        ciIndex: String,
        at: Instant,
    ): Boolean

    /** 보관 기간이 지난 기록을 지운다. 지운 수를 돌려준다 */
    fun deletePurgeable(at: Instant): Int
}
