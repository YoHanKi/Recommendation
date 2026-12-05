package com.whik.application.zone

/** 지오펜스 유스케이스 입력 */
class ZoneCommand private constructor() {
    /** @property type 구역 종류 이름. 도메인 enum으로 바꾸는 일은 서비스가 한다 */
    data class Register(
        val name: String,
        val type: String,
        val vertices: List<Vertex>,
        val speedLimitKmh: Int?,
    )

    data class Vertex(
        val latitude: Double,
        val longitude: Double,
    )
}
