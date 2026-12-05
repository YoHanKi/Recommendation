package com.whik.application.penalty

import com.whik.domain.member.Member
import com.whik.domain.member.MemberRepository
import com.whik.domain.penalty.Penalty
import com.whik.domain.penalty.PenaltyRepository
import com.whik.domain.penalty.PenaltyType
import com.whik.domain.penalty.SuspensionPolicy
import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

/** 위반 기록(관리자), 자동·수동 이용 정지, 내 위반 내역 */
@Service
class PenaltyService(
    private val penaltyRepository: PenaltyRepository,
    private val rentalRepository: RentalRepository,
    private val memberRepository: MemberRepository,
    private val properties: PenaltyProperties,
    private val clock: Clock,
) {
    /** 대여 건에 위반을 기록하고, 기준을 넘으면 정지한다 */
    @Transactional
    fun issue(command: PenaltyCommand.Issue): PenaltyResult.Issued {
        val rental = rentalRepository.findById(command.rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        val member = findMember(rental.memberId)
        val now = clock.instant()
        val rule = properties.rule()

        val penalty = penaltyRepository.save(Penalty.of(member.id, rental.id, PenaltyType.parse(command.type), command.feeAmount, command.note, now))
        val suspended = SuspensionPolicy.evaluate(member, penaltyRepository.countByMemberIdSince(member.id, now.minus(rule.window)), rule, now)
        return PenaltyResult.Issued(PenaltyResult.Detail.from(penalty), member.suspendedUntil.takeIf { suspended })
    }

    @Transactional
    fun suspend(
        memberId: Long,
        days: Long,
    ): PenaltyResult.Suspension {
        val member = findMember(memberId)
        member.suspend(clock.instant().plus(Duration.ofDays(days)))
        return suspensionOf(member)
    }

    @Transactional
    fun lift(memberId: Long): PenaltyResult.Suspension {
        val member = findMember(memberId)
        member.liftSuspension()
        return suspensionOf(member)
    }

    @Transactional(readOnly = true)
    fun myPenalties(memberId: Long): List<PenaltyResult.Detail> = penaltyRepository.findByMemberId(memberId).map(PenaltyResult.Detail::from)

    private fun suspensionOf(member: Member) =
        PenaltyResult.Suspension(member.id, member.displayStatusAt(clock.instant()).name, member.suspendedUntil.takeIf { member.isSuspendedAt(clock.instant()) })

    private fun findMember(memberId: Long): Member = memberRepository.findById(memberId) ?: throw WhikException(ErrorCode.MEMBER_NOT_FOUND)
}
