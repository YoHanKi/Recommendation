package com.whik.application.member

import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.domain.member.MemberRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class MemberQueryService(
    private val memberRepository: MemberRepository,
    private val identityRepository: IdentityVerificationRepository,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun me(memberId: Long): MemberResult.Detail {
        val member = memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        val identity = identityRepository.findByMemberId(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        return MemberResult.Detail.of(member, identity, clock.instant())
    }
}
