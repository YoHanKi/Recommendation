package com.whik.application.member

import com.whik.domain.identity.IdentityVerification
import com.whik.domain.member.Member

/**
 * @property agreedTerms 약관 종류 이름. 도메인 enum으로 바꾸는 일은 서비스가 한다 (presentation은 도메인 타입을 모른다)
 */
data class JoinCommand(
    val identityToken: String,
    val agreedTerms: Set<String>,
) {
    override fun toString(): String = "JoinCommand(identityToken=****, agreedTerms=$agreedTerms)"
}

/** 개인정보는 분류표의 "응답·화면" 열대로 마스킹한 값만 담는다. */
data class MemberResult(
    val memberId: Long,
    val memberKey: String,
    val status: String,
    val maskedName: String,
    val maskedPhone: String,
) {
    companion object {
        fun of(
            member: Member,
            identity: IdentityVerification,
        ): MemberResult =
            MemberResult(
                memberId = member.id,
                memberKey = member.memberKey,
                status = member.status.name,
                maskedName = identity.name.masked(),
                maskedPhone = identity.phone.masked(),
            )
    }
}
