package com.whik.domain.payment

// 결제가 "PG에 보낼 준비가 됐다"고 돌려주는 값. 서비스는 transaction을 저장하고, 트랜잭션 밖에서 request를 보낸다.

data class ApprovalAttempt(
    val provider: PgProvider,
    val transaction: PgTransaction,
    val request: ApprovalRequest,
)

data class CancelAttempt(
    val provider: PgProvider,
    val transaction: PgTransaction,
    val request: CancelRequest,
)

data class InquiryAttempt(
    val provider: PgProvider,
    val transactionId: Long,
    val request: InquiryRequest,
)

/** @property balanceAtInquiry 조회를 준비할 때의 우리 잔액. 결과를 반영할 때 잔액이 바뀌어 있으면 판단하지 않는다 */
data class CancelInquiryAttempt(
    val provider: PgProvider,
    val transactionId: Long,
    val balanceAtInquiry: Long,
    val request: CancelInquiryRequest,
)
