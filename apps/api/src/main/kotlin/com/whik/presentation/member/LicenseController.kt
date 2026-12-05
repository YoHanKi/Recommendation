package com.whik.presentation.member

import com.whik.application.member.LicenseCommand
import com.whik.application.member.LicenseResult
import com.whik.application.member.LicenseService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
class LicenseController(
    private val licenseService: LicenseService,
) {
    /** 확인 결과가 유효하지 않아도 200으로 상태(EXPIRED 등)를 돌려준다. 대여 가능 여부는 대여 시점에 판단한다. */
    @PostMapping("/members/me/license")
    fun register(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: LicenseRequest,
    ): LicenseResponse = LicenseResponse.from(licenseService.register(memberId, request.toCommand()))
}

/**
 * @property licenseNumber 12자리 (하이픈 허용: 11-23-123456-78)
 * @property uniqueIdConsent 고유식별정보 처리 동의
 */
data class LicenseRequest(
    @field:Pattern(regexp = "^\\d{2}-?\\d{2}-?\\d{6}-?\\d{2}$") val licenseNumber: String,
    @field:NotNull val uniqueIdConsent: Boolean?,
) {
    fun toCommand(): LicenseCommand = LicenseCommand(licenseNumber, uniqueIdConsent == true)

    override fun toString(): String = "LicenseRequest(licenseNumber=****, uniqueIdConsent=$uniqueIdConsent)"
}

data class LicenseResponse(
    val status: String,
    val licenseType: String?,
    val maskedLicenseNumber: String,
    val nextVerificationAt: Instant,
) {
    companion object {
        fun from(result: LicenseResult): LicenseResponse =
            LicenseResponse(result.status, result.licenseType, result.maskedLicenseNumber, result.nextVerificationAt)
    }
}
