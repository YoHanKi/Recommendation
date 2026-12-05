package com.whik.application.member

/** 회원 유스케이스 입력. 개인정보가 담긴 값은 toString()에서 가린다 */
class MemberCommand private constructor() {
    /**
     * @property agreedTerms 약관 종류 이름. 도메인 enum으로 바꾸는 일은 서비스가 한다 (presentation은 도메인 타입을 모른다)
     */
    data class Join(
        val identityToken: String,
        val agreedTerms: Set<String>,
        val referralCode: String?,
    ) {
        override fun toString(): String = "MemberCommand.Join(identityToken=****, agreedTerms=$agreedTerms, referralCode=$referralCode)"
    }

    data class RegisterLicense(
        val licenseNumber: String,
        val uniqueIdConsent: Boolean,
    ) {
        override fun toString(): String = "MemberCommand.RegisterLicense(licenseNumber=****, uniqueIdConsent=$uniqueIdConsent)"
    }
}
