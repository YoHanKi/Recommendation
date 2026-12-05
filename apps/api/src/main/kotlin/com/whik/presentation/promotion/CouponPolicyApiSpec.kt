package com.whik.presentation.promotion

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag

/** 쿠폰 정의 API 문서. 구현은 [CouponPolicyController] */
@Tag(name = "쿠폰 정의 (관리자)", description = "할인 방식·발급 방식·기간·선착순 수량을 정한 쿠폰을 만든다")
interface CouponPolicyApiSpec {
    @Operation(
        summary = "쿠폰 정의 만들기",
        description = "할인: 정액, 정률(최대 할인액), 잠금 해제 무료, 주행 N분 무료. 발급: 가입 자동(WELCOME), 코드 입력(CODE), 초대 보상(REFERRAL_REWARD). " +
            "선착순 수량은 동시 발급 시 초과될 수 있다 (알려진 한계, Phase 3에서 재현 후 개선).",
    )
    @ApiResponse(responseCode = "201", description = "만들어짐")
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST: 할인율 범위, 코드형인데 코드 없음 등")
    @ApiResponse(responseCode = "409", description = "DUPLICATE_REQUEST: 같은 코드가 있다")
    fun create(request: PromotionRequest.CreatePolicy): PromotionResponse.Policy
}
