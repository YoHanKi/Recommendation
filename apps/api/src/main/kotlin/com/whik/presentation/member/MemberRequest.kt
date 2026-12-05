package com.whik.presentation.member

import com.whik.application.member.MemberCommand
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

/** 회원 API 요청. 개인정보·일회성 인증 값은 toString()에서 가린다 */
class MemberRequest private constructor() {
    /**
     * @property identityToken 앱이 본인확인기관에서 받은 인증 결과 토큰
     * @property agreedTerms 동의한 약관 종류 (SERVICE, PRIVACY_COLLECTION, LOCATION_BASED_SERVICE, MARKETING)
     * @property referralCode 초대한 사람의 초대 코드 (선택)
     */
    data class Join(
        @field:NotBlank val identityToken: String,
        @field:NotEmpty val agreedTerms: List<String>,
        @field:Size(max = 12) val referralCode: String? = null,
    ) {
        fun toCommand(): MemberCommand.Join = MemberCommand.Join(identityToken, agreedTerms.toSet(), referralCode?.takeIf { it.isNotBlank() })

        override fun toString(): String = "MemberRequest.Join(identityToken=****, agreedTerms=$agreedTerms, referralCode=$referralCode)"
    }

    /**
     * @property licenseNumber 12자리 (하이픈 허용: 11-23-123456-78)
     * @property uniqueIdConsent 고유식별정보 처리 동의
     */
    data class RegisterLicense(
        @field:Pattern(regexp = "^\\d{2}-?\\d{2}-?\\d{6}-?\\d{2}$") val licenseNumber: String,
        @field:NotNull val uniqueIdConsent: Boolean?,
    ) {
        fun toCommand(): MemberCommand.RegisterLicense = MemberCommand.RegisterLicense(licenseNumber, uniqueIdConsent == true)

        override fun toString(): String = "MemberRequest.RegisterLicense(licenseNumber=****, uniqueIdConsent=$uniqueIdConsent)"
    }

    /**
     * @property authToken 토스 authKey 또는 이지페이 authorizationId
     */
    data class CompleteCardRegistration(
        @field:NotNull val registrationId: Long?,
        @field:NotBlank val authToken: String,
    ) {
        override fun toString(): String = "MemberRequest.CompleteCardRegistration(registrationId=$registrationId, authToken=****)"
    }
}
