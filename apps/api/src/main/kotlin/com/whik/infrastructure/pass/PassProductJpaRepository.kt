package com.whik.infrastructure.pass

import com.whik.domain.pass.PassProduct
import org.springframework.data.jpa.repository.JpaRepository

interface PassProductJpaRepository : JpaRepository<PassProduct, Long>
