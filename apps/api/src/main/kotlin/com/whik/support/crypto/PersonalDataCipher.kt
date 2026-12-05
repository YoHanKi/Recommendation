package com.whik.support.crypto

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 개인정보·결제 자격 증명 암복호화 (AES-256-GCM).
 *
 * 저장 형식: `{키 버전}:{base64(IV 12바이트 + 암호문 + 인증 태그 16바이트)}`
 * - IV를 매번 새로 만들므로 같은 평문도 매번 다른 암호문이 된다. 그래서 암호문으로 검색할 수 없다 (검색은 [BlindIndexer]).
 * - 인증 태그로 위변조를 검출한다. 암호문이 바뀌었으면 복호화가 예외로 실패한다.
 * - 키 버전을 앞에 붙여, 새 키로 바꾼 뒤에도 옛 키로 암호화한 값을 읽을 수 있다.
 *
 * 예외 메시지에 평문·암호문을 넣지 않는다.
 */
class PersonalDataCipher(
    keys: Map<String, ByteArray>,
    private val activeVersion: String,
) {
    private val keys: Map<String, SecretKeySpec> = keys.mapValues { (version, key) ->
        require(key.size == KEY_BYTES) { "암호화 키 $version 의 길이가 32바이트가 아니다" }
        SecretKeySpec(key, ALGORITHM)
    }
    private val random = SecureRandom()

    init {
        require(activeVersion in this.keys) { "활성 키 버전 $activeVersion 의 키가 없다" }
        require(this.keys.keys.none { SEPARATOR in it }) { "키 버전에 '$SEPARATOR'를 쓸 수 없다" }
    }

    fun encrypt(plain: String): String {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keys.getValue(activeVersion), GCMParameterSpec(TAG_BITS, iv))
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return activeVersion + SEPARATOR + Base64.getEncoder().encodeToString(iv + sealed)
    }

    fun decrypt(stored: String): String {
        val version = stored.substringBefore(SEPARATOR, missingDelimiterValue = "")
        val key = keys[version] ?: throw IllegalStateException("알 수 없는 암호화 키 버전: '$version'")
        val bytes = Base64.getDecoder().decode(stored.substringAfter(SEPARATOR))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }

    override fun toString(): String = "PersonalDataCipher(activeVersion=$activeVersion, keys=****)"

    companion object {
        private const val ALGORITHM = "AES"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_BYTES = 32
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val SEPARATOR = ':'
    }
}
