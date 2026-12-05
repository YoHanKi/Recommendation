package com.whik.infrastructure.identity

import com.whik.domain.identity.BirthDate
import com.whik.domain.identity.ConnectingInfo
import com.whik.domain.identity.LicenseNumber
import com.whik.domain.identity.PersonName
import com.whik.domain.identity.PhoneNumber
import com.whik.support.crypto.EncryptedAttributeConverter
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable
import java.time.LocalDate

// 본인인증 개인정보 암호화 컨버터. autoApply라서 엔티티에 @Convert가 없어도 이 타입의 필드에 모두 적용된다.
// 생성자 주입은 Spring Boot가 Hibernate에 연결해 둔 Spring 빈 컨테이너가 해 준다.
// @Immutable: 값 객체가 불변임을 알려, Hibernate가 스냅샷을 만들 때 컨버터를 왕복(암호화+복호화)하지 않게 한다.

@Immutable
@Converter(autoApply = true)
class ConnectingInfoConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<ConnectingInfo>(cipher, { it.value }, ::ConnectingInfo)

@Immutable
@Converter(autoApply = true)
class PersonNameConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<PersonName>(cipher, { it.value }, ::PersonName)

@Immutable
@Converter(autoApply = true)
class BirthDateConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<BirthDate>(cipher, { it.value.toString() }, { BirthDate(LocalDate.parse(it)) })

@Immutable
@Converter(autoApply = true)
class LicenseNumberConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<LicenseNumber>(cipher, { it.value }, ::LicenseNumber)

@Immutable
@Converter(autoApply = true)
class PhoneNumberConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<PhoneNumber>(cipher, { it.value }, ::PhoneNumber)
