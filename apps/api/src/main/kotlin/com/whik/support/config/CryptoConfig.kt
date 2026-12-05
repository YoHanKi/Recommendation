package com.whik.support.config

import com.whik.support.crypto.BlindIndexer
import com.whik.support.crypto.CryptoProperties
import com.whik.support.crypto.PersonalDataCipher
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.Base64

/**
 * 키가 없거나 잘못되면 기동을 멈춘다. 키 없이 떠서 평문을 저장하는 일이 없게 한다.
 */
@Configuration
@EnableConfigurationProperties(CryptoProperties::class)
class CryptoConfig {
    @Bean
    fun personalDataCipher(properties: CryptoProperties): PersonalDataCipher {
        check(properties.activeKeyVersion.isNotBlank()) { "whik.crypto.active-key-version이 없다 (환경변수 WHIK_CRYPTO_ACTIVE_KEY_VERSION)" }
        val keys = properties.encryptionKeys.filterValues { it.isNotBlank() }.mapValues { decode(it.value) }
        return PersonalDataCipher(keys, properties.activeKeyVersion)
    }

    @Bean
    fun blindIndexer(properties: CryptoProperties): BlindIndexer {
        check(properties.blindIndexKey.isNotBlank()) { "whik.crypto.blind-index-key가 없다 (환경변수 WHIK_CRYPTO_BLIND_INDEX_KEY)" }
        return BlindIndexer(decode(properties.blindIndexKey))
    }

    private fun decode(base64: String): ByteArray = Base64.getDecoder().decode(base64)
}
