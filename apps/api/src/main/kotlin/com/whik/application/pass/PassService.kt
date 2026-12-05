package com.whik.application.pass

import com.whik.domain.member.MemberRepository
import com.whik.domain.pass.MemberPass
import com.whik.domain.pass.MemberPassRepository
import com.whik.domain.pass.PassProduct
import com.whik.domain.pass.PassProductRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** 이용권 상품(관리자), 지급(관리자, 구매는 결제 작업 때), 내 이용권 */
@Service
class PassService(
    private val productRepository: PassProductRepository,
    private val memberPassRepository: MemberPassRepository,
    private val memberRepository: MemberRepository,
    private val clock: Clock,
) {
    @Transactional
    fun createProduct(command: PassCommand.CreateProduct): PassResult.Product {
        val product = PassProduct.create(command.name, command.durationDays, command.freeUnlock, command.dailyFreeMinutes, command.price, clock.instant())
        return PassResult.Product.from(productRepository.save(product))
    }

    /** 지금부터 상품 기간만큼. 유효한 이용권이 있으면 거절 (기간이 겹치면 어느 혜택을 쓸지 모호해진다) */
    @Transactional
    fun grant(
        memberId: Long,
        productId: Long,
    ): PassResult.MemberPass {
        memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
        val product = productRepository.findById(productId) ?: throw WhikException(ErrorCode.PASS_PRODUCT_NOT_FOUND)
        val now = clock.instant()
        if (memberPassRepository.findValidAt(memberId, now) != null) throw WhikException(ErrorCode.PASS_ALREADY_ACTIVE)
        return PassResult.MemberPass.of(memberPassRepository.save(MemberPass.grant(memberId, product, now)), product, now)
    }

    @Transactional(readOnly = true)
    fun myPasses(memberId: Long): List<PassResult.MemberPass> {
        val now = clock.instant()
        return memberPassRepository.findByMemberId(memberId).mapNotNull { pass ->
            productRepository.findById(pass.productId)?.let { PassResult.MemberPass.of(pass, it, now) }
        }
    }
}
