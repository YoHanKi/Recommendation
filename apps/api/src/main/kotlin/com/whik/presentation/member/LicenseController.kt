package com.whik.presentation.member

import com.whik.application.member.LicenseService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class LicenseController(
    private val licenseService: LicenseService,
) {
    /** 확인 결과가 유효하지 않아도 200으로 상태(EXPIRED 등)를 돌려준다. 대여 가능 여부는 대여 시점에 판단한다. */
    @PostMapping("/members/me/license")
    fun register(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: MemberRequest.RegisterLicense,
    ): MemberResponse.License = MemberResponse.License.from(licenseService.register(memberId, request.toCommand()))
}
