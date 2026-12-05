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
