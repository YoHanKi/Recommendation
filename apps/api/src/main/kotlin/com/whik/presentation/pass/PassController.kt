package com.whik.presentation.pass

import com.whik.application.pass.PassService
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
class PassController(
    private val passService: PassService,
) : PassApiSpec {
    @PostMapping("/api/v1/pass-products")
    @ResponseStatus(HttpStatus.CREATED)
    override fun createProduct(
        @Valid @RequestBody request: PassRequest.CreateProduct,
    ): PassResponse.Product = PassResponse.Product.from(passService.createProduct(request.toCommand()))

    @PostMapping("/api/v1/members/{memberId}/passes")
    @ResponseStatus(HttpStatus.CREATED)
    override fun grant(
        @PathVariable memberId: Long,
        @Valid @RequestBody request: PassRequest.Grant,
    ): PassResponse.MemberPass = PassResponse.MemberPass.from(passService.grant(memberId, request.productId!!))

    @GetMapping("/api/v1/members/me/passes")
    override fun myPasses(
        @CurrentMemberId memberId: Long,
    ): List<PassResponse.MemberPass> = passService.myPasses(memberId).map(PassResponse.MemberPass::from)
}
