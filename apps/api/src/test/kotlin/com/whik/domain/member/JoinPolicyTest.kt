package com.whik.domain.member

import com.whik.domain.identity.BirthDate
import com.whik.domain.identity.PersonName
import com.whik.domain.identity.PhoneNumber
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

class JoinPolicyTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val required = TermsType.REQUIRED_FOR_JOIN

    @Test
    fun `만 16세가 되는 생일부터 가입할 수 있다`() {
        JoinPolicy.check(BirthDate(LocalDate.of(2010, 12, 5)), required, alreadyJoined = false, today = today)

        assertThatThrownBy { JoinPolicy.check(BirthDate(LocalDate.of(2010, 12, 6)), required, false, today) }
            .isInstanceOf(WhikException::class.java)
            .extracting("errorCode").isEqualTo(ErrorCode.UNDER_AGE)
    }

    @Test
    fun `필수 약관이 하나라도 빠지면 거절한다`() {
        assertThatThrownBy { JoinPolicy.check(BirthDate(LocalDate.of(1990, 1, 1)), required - TermsType.SERVICE, false, today) }
            .extracting("errorCode").isEqualTo(ErrorCode.REQUIRED_TERMS_NOT_AGREED)
    }

    @Test
    fun `이미 가입한 사람이면 다른 조건보다 먼저 거절한다`() {
        assertThatThrownBy { JoinPolicy.check(BirthDate(LocalDate.of(2020, 1, 1)), emptySet(), true, today) }
            .extracting("errorCode").isEqualTo(ErrorCode.ALREADY_JOINED)
    }

    @Test
    fun `개인정보 값 객체는 toString에 원문을 남기지 않는다`() {
        assertThat(PersonName("홍길동").toString()).doesNotContain("길")
        assertThat(PersonName("남궁민수").masked()).isEqualTo("남**수")
        assertThat(PhoneNumber.of("010-1234-5678").toString()).isEqualTo("PhoneNumber(010-****-5678)")
        assertThat(BirthDate(LocalDate.of(1990, 1, 1)).toString()).doesNotContain("1990")
    }
}
