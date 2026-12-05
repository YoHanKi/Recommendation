package com.whik.infrastructure.payment

import com.whik.domain.payment.BillingKey
import com.whik.support.crypto.EncryptedAttributeConverter
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable

/** 빌링키 암호화 컨버터. 이지페이 빌링키는 그것만으로 결제가 되므로 유출 위험이 특히 크다. */
@Immutable
@Converter(autoApply = true)
class BillingKeyConverter(
    cipher: PersonalDataCipher,
) : EncryptedAttributeConverter<BillingKey>(cipher, { it.value }, ::BillingKey)
