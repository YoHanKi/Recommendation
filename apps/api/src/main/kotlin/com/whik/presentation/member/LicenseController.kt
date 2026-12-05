package com.whik.presentation.member

import com.whik.application.member.LicenseService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/members/me/license")
class LicenseController(
    private val licenseService: LicenseService,
) : LicenseApiSpec {
    @PostMapping
    override fun register(
        @CurrentMemberId memberId: Long,
        @Valid @RequestBody request: MemberRequest.RegisterLicense,
    ): MemberResponse.License = MemberResponse.License.from(licenseService.register(memberId, request.toCommand()))
}
