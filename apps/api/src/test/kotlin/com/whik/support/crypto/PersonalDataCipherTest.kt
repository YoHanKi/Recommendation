package com.whik.support.crypto

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.Base64
import javax.crypto.AEADBadTagException

class PersonalDataCipherTest {
    private val v1 = ByteArray(32) { 1 }
    private val v2 = ByteArray(32) { 2 }
    private val cipher = PersonalDataCipher(mapOf("v1" to v1, "v2" to v2), activeVersion = "v2")

    @Test
    fun `암호화한 값을 복호화하면 원래 값이 된다`() {
        val stored = cipher.encrypt("홍길동")

        assertThat(stored).startsWith("v2:").doesNotContain("홍길동")
        assertThat(cipher.decrypt(stored)).isEqualTo("홍길동")
    }

    @Test
    fun `같은 평문도 매번 다른 암호문이 된다`() {
        assertThat(cipher.encrypt("01012345678")).isNotEqualTo(cipher.encrypt("01012345678"))
    }

    @Test
    fun `옛 키 버전으로 암호화한 값도 읽는다`() {
        val old = PersonalDataCipher(mapOf("v1" to v1), activeVersion = "v1").encrypt("1990-01-01")

        assertThat(cipher.decrypt(old)).isEqualTo("1990-01-01")
    }

    @Test
    fun `암호문이 바뀌면 복호화가 실패한다`() {
        val stored = cipher.encrypt("홍길동")
        val bytes = Base64.getDecoder().decode(stored.substringAfter(':'))
        bytes[bytes.size - 1] = (bytes.last() + 1).toByte()
        val tampered = "v2:" + Base64.getEncoder().encodeToString(bytes)

        assertThatThrownBy { cipher.decrypt(tampered) }.isInstanceOf(AEADBadTagException::class.java)
    }

    @Test
    fun `모르는 키 버전이면 실패하고 메시지에 값이 남지 않는다`() {
        assertThatThrownBy { cipher.decrypt("v9:AAAA") }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageNotContaining("AAAA")
    }

    @Test
    fun `블라인드 인덱스는 같은 입력에 같은 값이고 용도가 다르면 다르다`() {
        val indexer = BlindIndexer(ByteArray(32) { 3 })

        assertThat(indexer.index("ci", "abc")).isEqualTo(indexer.index("ci", "abc"))
        assertThat(indexer.index("ci", "abc")).isNotEqualTo(indexer.index("phone", "abc"))
    }
}
