package com.whik.infrastructure.identity

import com.whik.domain.identity.BirthDate
import com.whik.domain.identity.ConnectingInfo
import com.whik.domain.identity.IdentityVerifier
import com.whik.domain.identity.PersonName
import com.whik.domain.identity.PhoneNumber
import com.whik.domain.identity.VerifiedIdentity
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Base64

/**
 * 본인확인기관 가짜 구현. 실제 기관은 계약이 필요해서, 같은 모양의 결과를 돌려주는 구현만 둔다.
 *
 * 토큰 형식: `fake:{이름}:{생년월일 yyyyMMdd}:{휴대폰}` (예: `fake:홍길동:19950101:01012345678`)
 * CI는 이름·생년월일·휴대폰으로 결정적으로 만든다. 같은 사람이면 같은 CI가 나와 중복 가입을 시험할 수 있다.
 * 실제 CI처럼 88자(base64)다.
 */
@Component
class FakeIdentityVerifier : IdentityVerifier {
    override fun verify(token: String): VerifiedIdentity {
        val parts = token.split(':')
        if (parts.size != 4 || parts[0] != PREFIX) throw WhikException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "토큰 형식 오류")
        val (_, name, birth, phone) = parts
        return try {
            VerifiedIdentity(
                ci = ConnectingInfo(fakeCi(name, birth, phone)),
                name = PersonName(name),
                birthDate = BirthDate(LocalDate.parse(birth, BIRTH_FORMAT)),
                phone = PhoneNumber.of(phone),
                provider = PROVIDER,
            )
        } catch (e: IllegalArgumentException) {
            throw WhikException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "토큰 값 오류")
        } catch (e: DateTimeParseException) {
            throw WhikException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "토큰 생년월일 오류")
        }
    }

    private fun fakeCi(vararg values: String): String {
        val digest = MessageDigest.getInstance("SHA-512").digest(values.joinToString("|").toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest.copyOf(CI_BYTES))
    }

    companion object {
        private const val PREFIX = "fake"
        private const val PROVIDER = "FAKE"
        private const val CI_BYTES = 64 // base64로 88자
        private val BIRTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    }
}
