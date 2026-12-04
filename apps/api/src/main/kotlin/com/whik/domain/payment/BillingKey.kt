package com.whik.domain.payment

/**
 * PG가 발급한 빌링키. 결제 자격 증명이라 로그·예외에 원문이 남지 않도록 toString을 가린다.
 */
class BillingKey(val value: String) {
    init {
        require(value.isNotBlank()) { "빌링키가 비어 있다" }
    }

    override fun equals(other: Any?): Boolean = other is BillingKey && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = "BillingKey(****)"
}
