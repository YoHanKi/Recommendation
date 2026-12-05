package com.whik.domain.identity

/**
 * 본인확인기관 포트. 앱이 본인인증 후 받은 결과 토큰으로 인증 결과를 조회한다.
 * 확인할 수 없으면 WhikException(IDENTITY_VERIFICATION_FAILED)을 던진다.
 *
 * 성별·주소처럼 서비스에 필요 없는 값은 기관 응답에 있어도 여기로 가져오지 않는다 (최소 수집).
 */
interface IdentityVerifier {
    fun verify(token: String): VerifiedIdentity
}

data class VerifiedIdentity(
    val ci: ConnectingInfo,
    val name: PersonName,
    val birthDate: BirthDate,
    val phone: PhoneNumber,
    val provider: String,
)
