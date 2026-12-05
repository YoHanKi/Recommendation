package com.whik.experiment

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable

/**
 * EXP-01 B안(명시적 암복호화) 흉내: 같은 테이블을 암호문 문자열 그대로 읽는 읽기 전용 엔티티.
 * 컨버터는 값 객체 타입(PersonName 등)에만 걸리므로 String 필드는 암호문이 그대로 온다.
 * 테스트 클래스패스의 엔티티라 모든 테스트 컨텍스트에 스캔된다. 같은 테이블의 컬럼은 IdentityVerification과 같은 논리 이름으로 매핑해야 한다
 * (memberId를 member_id로 명시하면 DuplicateMappingException).
 */
@Entity
@Immutable
@Table(name = "identity_verifications")
class RawIdentityRow(
    @Id val id: Long,
    val memberId: Long,
    @Column(name = "name") val encryptedName: String,
)
