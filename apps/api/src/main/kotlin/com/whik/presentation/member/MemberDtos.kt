package com.whik.presentation.member

import com.whik.application.member.JoinCommand
import com.whik.application.member.MemberResult
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty

/**
 * @property identityToken 앱이 본인확인기관에서 받은 인증 결과 토큰
 * @property agreedTerms 동의한 약관 종류 (SERVICE, PRIVACY_COLLECTION, LOCATION_BASED_SERVICE, MARKETING)
 */
data class JoinRequest(
    @field:NotBlank val identityToken: String,
    @field:NotEmpty val agreedTerms: List<String>,
) {
    fun toCommand(): JoinCommand = JoinCommand(identityToken, agreedTerms.toSet())

    override fun toString(): String = "JoinRequest(identityToken=****, agreedTerms=$agreedTerms)"
}

data class MemberResponse(
    val memberId: Long,
    val memberKey: String,
    val status: String,
    val maskedName: String,
    val maskedPhone: String,
) {
    companion object {
        fun from(result: MemberResult): MemberResponse =
            MemberResponse(result.memberId, result.memberKey, result.status, result.maskedName, result.maskedPhone)
    }
}
