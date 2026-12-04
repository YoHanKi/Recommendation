package com.whik.support.crypto

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class HmacSha256Test {
    @Test
    fun `알려진 테스트 벡터와 같은 값을 만든다`() {
        assertThat(HmacSha256.hex("key", "The quick brown fox jumps over the lazy dog"))
            .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8")
    }

    @Test
    fun `대소문자가 달라도 같은 값으로 본다`() {
        assertThat(HmacSha256.matches("abcdef", "ABCDEF")).isTrue()
        assertThat(HmacSha256.matches("abcdef", null)).isFalse()
    }
}
