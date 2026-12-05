package com.whik.support.crypto

import jakarta.persistence.AttributeConverter

/**
 * 값 객체를 문자열로 바꿔 암호화해 저장하는 JPA 컨버터의 공통 부분.
 *
 * 각 도메인의 infrastructure가 값 객체마다 하위 클래스를 `@Converter(autoApply = true)`로 만든다.
 * autoApply라서 엔티티에 `@Convert`를 붙이지 않아도 되고, 그래서 domain이 infrastructure를 몰라도 된다.
 */
abstract class EncryptedAttributeConverter<T : Any>(
    private val cipher: PersonalDataCipher,
    private val serialize: (T) -> String,
    private val deserialize: (String) -> T,
) : AttributeConverter<T, String> {
    override fun convertToDatabaseColumn(attribute: T?): String? = attribute?.let { cipher.encrypt(serialize(it)) }

    override fun convertToEntityAttribute(dbData: String?): T? = dbData?.let { deserialize(cipher.decrypt(it)) }
}
