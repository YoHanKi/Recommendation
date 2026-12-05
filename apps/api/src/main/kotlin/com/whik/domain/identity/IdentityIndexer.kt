package com.whik.domain.identity

/**
 * 블라인드 인덱스 포트. 암호화한 값을 찾을 때 쓰는 검색용 값을 만든다.
 * 키가 필요한 기술 기능이라 구현은 infrastructure에 있다.
 */
interface IdentityIndexer {
    fun indexOf(ci: ConnectingInfo): String

    fun indexOf(phone: PhoneNumber): String
}
