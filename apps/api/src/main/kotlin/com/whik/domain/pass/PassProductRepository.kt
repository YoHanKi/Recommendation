package com.whik.domain.pass

interface PassProductRepository {
    fun save(product: PassProduct): PassProduct

    fun findById(id: Long): PassProduct?
}
