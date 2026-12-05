package com.whik.infrastructure.pass

import com.whik.domain.pass.PassProduct
import com.whik.domain.pass.PassProductRepository
import org.springframework.stereotype.Repository

@Repository
class PassProductRepositoryAdapter(
    private val jpa: PassProductJpaRepository,
) : PassProductRepository {
    override fun save(product: PassProduct): PassProduct = jpa.save(product)

    override fun findById(id: Long): PassProduct? = jpa.findById(id).orElse(null)
}
