package com.whik.support.crypto

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 키는 저장소에 두지 않고 환경변수로 주입한다. 값은 base64로 인코딩한 32바이트.
 *
 * @property encryptionKeys 키 버전 → 키. 키를 교체할 때는 새 버전을 추가하고 [activeKeyVersion]만 바꾼다
 */
@ConfigurationProperties("whik.crypto")
class CryptoProperties(
    val activeKeyVersion: String = "",
    val encryptionKeys: Map<String, String> = emptyMap(),
    val blindIndexKey: String = "",
) {
    override fun toString(): String = "CryptoProperties(activeKeyVersion=$activeKeyVersion, encryptionKeys=****, blindIndexKey=****)"
}
