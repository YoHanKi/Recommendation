package com.whik.support.crypto

import java.security.MessageDigest
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object HmacSha256 {
    private const val ALGORITHM = "HmacSHA256"

    /** HMAC-SHA256 결과를 소문자 16진수 문자열로 돌려준다. */
    fun hex(secret: String, message: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM))
        return HexFormat.of().formatHex(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
    }

    /** 비교 시간이 값에 따라 달라지지 않게 비교한다 (타이밍 공격 방지). */
    fun matches(expectedHex: String, actualHex: String?): Boolean =
        actualHex != null &&
            MessageDigest.isEqual(expectedHex.toByteArray(Charsets.UTF_8), actualHex.lowercase().toByteArray(Charsets.UTF_8))
}
