package com.whik.domain.payment

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class BillingKeyTest {
    @Test
    fun `toString에 빌링키 원문이 남지 않는다`() {
        val key = BillingKey("bk_secret_value")

        assertThat(key.toString()).doesNotContain("bk_secret_value")
        assertThat(ApprovalRequestFixture.with(key).toString()).doesNotContain("bk_secret_value")
    }
}

private object ApprovalRequestFixture {
    fun with(key: BillingKey) =
        ApprovalRequest("order-1", "휙 대여 요금", 1000, key, null, "idem-1", java.time.Instant.EPOCH)
}
