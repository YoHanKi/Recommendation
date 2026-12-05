package com.whik.domain.identity

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class DriverLicenseTest {
    private val now = Instant.parse("2026-12-05T00:00:00Z")
    private val number = LicenseNumber.of("11-23-123456-78")

    @Test
    fun `유효로 확인된 면허는 재확인 시점 전까지만 유효하다`() {
        val license = DriverLicense.register(1L, number, LicenseCheckResult.Valid(LicenseType.CLASS2_ORDINARY), now)

        assertThat(license.isValidAt(now.plus(DriverLicense.REVERIFY_INTERVAL).minusSeconds(1))).isTrue()
        assertThat(license.isValidAt(now.plus(DriverLicense.REVERIFY_INTERVAL))).isFalse()
    }

    @Test
    fun `유효하지 않은 결과는 기간과 관계없이 무효다`() {
        val license = DriverLicense.register(1L, number, LicenseCheckResult.Invalid(LicenseStatus.EXPIRED), now)

        assertThat(license.isValidAt(now)).isFalse()
        assertThat(license.licenseType).isNull()
    }
}
