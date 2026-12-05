package com.whik.presentation.member

import com.whik.application.member.JoinService
import com.whik.application.member.MemberQueryService
import com.whik.application.member.WithdrawalService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members")
class MemberController(
    private val joinService: JoinService,
    private val memberQueryService: MemberQueryService,
    private val withdrawalService: WithdrawalService,
) : MemberApiSpec {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    override fun join(
        @Valid @RequestBody request: MemberRequest.Join,
    ): MemberResponse.Detail = MemberResponse.Detail.from(joinService.join(request.toCommand()))

    @GetMapping("/me")
    override fun me(
        @CurrentMemberId memberId: Long,
    ): MemberResponse.Detail = MemberResponse.Detail.from(memberQueryService.me(memberId))

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    override fun withdraw(
        @CurrentMemberId memberId: Long,
    ) = withdrawalService.withdraw(memberId)
}
