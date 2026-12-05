package com.whik.presentation.zone

import com.whik.application.zone.ZoneCommand
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

/** 지오펜스 API 요청 */
class ZoneRequest private constructor() {
    /**
     * @property type OPERATION_AREA, NO_PARKING, SLOW_DOWN, NO_RIDING
     * @property vertices 꼭짓점을 차례로 (3~500개). 마지막에 첫 꼭짓점을 반복해도 된다
     * @property speedLimitKmh SLOW_DOWN에만 쓴다
     */
    data class Register(
        @field:NotBlank @field:Size(max = 100) val name: String,
        @field:NotBlank val type: String,
        @field:Size(min = 3, max = 500) val vertices: List<@Valid Vertex>,
        @field:Positive val speedLimitKmh: Int?,
    ) {
        fun toCommand(): ZoneCommand.Register =
            ZoneCommand.Register(name, type, vertices.map { ZoneCommand.Vertex(it.latitude!!, it.longitude!!) }, speedLimitKmh)
    }

    data class Vertex(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val latitude: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val longitude: Double?,
    )

    /** 지도 화면 범위 (?minLat=&maxLat=&minLng=&maxLng=). 위도·경도 각각 0.5도까지 */
    data class Viewport(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val minLat: Double?,
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val maxLat: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val minLng: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val maxLng: Double?,
    )

    /** 반납 가능 위치 확인 (?lat=&lng=) */
    data class ReturnCheck(
        @field:NotNull @field:DecimalMin("-90") @field:DecimalMax("90") val lat: Double?,
        @field:NotNull @field:DecimalMin("-180") @field:DecimalMax("180") val lng: Double?,
    )
}
