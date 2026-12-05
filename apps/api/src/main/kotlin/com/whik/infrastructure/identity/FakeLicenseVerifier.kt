package com.whik.infrastructure.identity

import com.whik.domain.identity.BirthDate
import com.whik.domain.identity.LicenseCheckResult
import com.whik.domain.identity.LicenseNumber
import com.whik.domain.identity.LicenseStatus
import com.whik.domain.identity.LicenseType
import com.whik.domain.identity.LicenseVerifier
import com.whik.domain.identity.PersonName
import org.springframework.stereotype.Component

/**
 * 운전면허 진위확인 가짜 구현. 면허번호 끝 두 자리로 결과를 정한다.
 * 99: 정지·취소, 98: 만료, 97: 정보 불일치, 그 외: 유효(2종 보통)
 */
@Component
class FakeLicenseVerifier : LicenseVerifier {
    override fun verify(
        name: PersonName,
        birthDate: BirthDate,
        licenseNumber: LicenseNumber,
    ): LicenseCheckResult =
        when (licenseNumber.value.takeLast(2)) {
            "99" -> LicenseCheckResult.Invalid(LicenseStatus.SUSPENDED_OR_REVOKED)
            "98" -> LicenseCheckResult.Invalid(LicenseStatus.EXPIRED)
            "97" -> LicenseCheckResult.Invalid(LicenseStatus.VERIFICATION_FAILED)
            else -> LicenseCheckResult.Valid(LicenseType.CLASS2_ORDINARY)
        }
}
