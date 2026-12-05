package com.whik.application.rental

import com.whik.domain.rental.RentalRepository
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RentalQueryService(
    private val rentalRepository: RentalRepository,
) {
    /** 대여 내역 (요금 항목). 본인 것만 볼 수 있다. */
    @Transactional(readOnly = true)
    fun get(
        memberId: Long,
        rentalId: Long,
    ): RentalResult {
        val rental = rentalRepository.findById(rentalId) ?: throw WhikException(ErrorCode.RENTAL_NOT_FOUND)
        rental.ensureOwnedBy(memberId)
        return RentalResult.of(rental, payment = null)
    }
}
