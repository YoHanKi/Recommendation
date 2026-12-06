package com.whik.experiment.pgintx

import com.whik.application.rental.ReturnService
import com.whik.presentation.rental.RentalRequest
import com.whik.presentation.rental.RentalResponse
import com.whik.support.web.CurrentMemberId
import jakarta.validation.Valid
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * EXP-02 반납 입구. 운영 반납 API(POST /api/v1/rentals/{rentalId}/return)와 요청 본문·헤더(X-Member-Id)가 같고,
 * 기동 시 정한 조건(whik.experiment.variant)에 따라 반납 흐름만 바꾼다. 부하 스크립트는 조건과 상관없이 이 경로 하나만 부른다.
 * C·C-NS·D는 운영 반납 서비스를 그대로 부른다 (결제는 C·C-NS면 실험 리스너, D면 운영 처리기가 이벤트로 이어받는다).
 */
@RestController
@RequestMapping("/experiments/rentals")
class ExperimentReturnController(
    @Value("\${${PgInTxExperimentConfig.VARIANT_PROPERTY}}") private val variant: ReturnVariant,
    private val inTransactionReturn: InTransactionReturn,
    private val splitTransactionReturn: SplitTransactionReturn,
    private val returnService: ReturnService,
) {
    @PostMapping("/{rentalId}/return")
    fun returnDevice(
        @CurrentMemberId memberId: Long,
        @PathVariable rentalId: Long,
        @Valid @RequestBody request: RentalRequest.Return,
    ): RentalResponse.Detail {
        val (lat, lng) = request.latitude!! to request.longitude!!
        val result =
            when (variant) {
                ReturnVariant.A -> inTransactionReturn.returnAndPay(memberId, rentalId, lat, lng)
                ReturnVariant.B -> splitTransactionReturn.returnThenPay(memberId, rentalId, lat, lng)
                ReturnVariant.C, ReturnVariant.C_NS, ReturnVariant.D -> returnService.returnDevice(memberId, rentalId, lat, lng)
            }
        return RentalResponse.Detail.from(result)
    }
}
