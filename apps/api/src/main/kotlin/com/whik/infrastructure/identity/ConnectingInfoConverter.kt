package com.whik.infrastructure.identity

import com.whik.domain.identity.ConnectingInfo
import com.whik.support.crypto.EncryptedAttributeConverter
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable

/**
 * CI 암호화 컨버터.
 * autoApply라서 엔티티에 @Convert가 없어도 이 타입의 필드에 모두 적용된다.
 * @Immutable: 값 객체가 불변이라 Hibernate가 스냅샷을 만들 때 컨버터를 왕복(암호화+복호화)하지 않게 한다.
 */
@Immutable
@Converter(autoApply = true)
class ConnectingInfoConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<ConnectingInfo>(cipher, { it.value }, ::ConnectingInfo)
