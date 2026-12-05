package com.whik.infrastructure.identity

import com.whik.ApiTestSupport
import com.whik.domain.identity.IdentityVerificationRepository
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.anyString
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.transaction.support.TransactionTemplate

/**
 * 암호화 컨버터가 언제 불리는지 센다.
 * 값 객체 컨버터에 @Immutable을 붙였으므로, 읽고 바꾸지 않은 엔티티를 flush해도 다시 암호화하지 않아야 한다.
 */
class EncryptedConverterTest : ApiTestSupport() {
    @MockitoSpyBean
    lateinit var cipher: PersonalDataCipher

    @Autowired
    lateinit var identityRepository: IdentityVerificationRepository

    @Autowired
    lateinit var entityManager: EntityManager

    @Autowired
    lateinit var transactionTemplate: TransactionTemplate

    @Test
    fun `읽기만 한 엔티티는 flush 때 다시 암호화하지 않는다`() {
        val memberId = join()
        clearInvocations(cipher)

        transactionTemplate.executeWithoutResult {
            val identity = identityRepository.findByMemberId(memberId)
            assertThat(identity).isNotNull
            entityManager.flush()
        }

        // 읽을 때 암호화 필드 4개(CI·이름·생년월일·휴대폰)를 한 번씩 복호화하고, 암호화는 하지 않는다
        verify(cipher, times(4)).decrypt(anyString())
        verify(cipher, never()).encrypt(anyString())
    }
}
