package com.whik.support.crypto

import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 암호화한 값을 찾기 위한 블라인드 인덱스 (HMAC-SHA256, 암호화 키와 다른 키).
 *
 * 같은 입력은 항상 같은 값이 되므로 동등 검색과 unique 제약에 쓸 수 있다.
 * 키 없는 해시(SHA-256)는 휴대폰 번호처럼 경우의 수가 적은 값을 전부 대입해 역산할 수 있어서 쓰지 않는다.
 *
 * @param purpose 용도별로 값을 다르게 만든다 (CI 인덱스와 휴대폰 인덱스를 서로 비교할 수 없게)
 */
class BlindIndexer(
    private val key: ByteArray,
) {
    init {
        require(key.size >= MIN_KEY_BYTES) { "블라인드 인덱스 키는 32바이트 이상이어야 한다" }
    }

    fun index(
        purpose: String,
        value: String,
    ): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(key, ALGORITHM))
        return HexFormat.of().formatHex(mac.doFinal("$purpose:$value".toByteArray(Charsets.UTF_8)))
    }

    override fun toString(): String = "BlindIndexer(key=****)"

    companion object {
        private const val ALGORITHM = "HmacSHA256"
        private const val MIN_KEY_BYTES = 32
    }
}
