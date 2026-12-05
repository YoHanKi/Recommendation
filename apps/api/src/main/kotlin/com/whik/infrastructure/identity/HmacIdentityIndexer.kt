package com.whik.infrastructure.identity

import com.whik.domain.identity.ConnectingInfo
import com.whik.domain.identity.IdentityIndexer
import com.whik.domain.identity.PhoneNumber
import com.whik.support.crypto.BlindIndexer
import org.springframework.stereotype.Component

@Component
class HmacIdentityIndexer(
    private val blindIndexer: BlindIndexer,
) : IdentityIndexer {
    override fun indexOf(ci: ConnectingInfo): String = blindIndexer.index("ci", ci.value)

    override fun indexOf(phone: PhoneNumber): String = blindIndexer.index("phone", phone.value)
}
