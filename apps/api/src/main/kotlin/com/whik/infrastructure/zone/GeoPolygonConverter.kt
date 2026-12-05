package com.whik.infrastructure.zone

import com.whik.domain.common.GeoPoint
import com.whik.domain.zone.GeoPolygon
import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter
import org.hibernate.annotations.Immutable
import tools.jackson.databind.json.JsonMapper

/**
 * 다각형 ↔ JSON 텍스트 `[[위도,경도],...]`. 개인정보가 아니라 암호화하지 않는다.
 * @Immutable: GeoPolygon은 불변이라 스냅샷용 왕복 변환(직렬화+파싱)을 하지 않게 한다.
 */
@Immutable
@Converter(autoApply = true)
class GeoPolygonConverter : AttributeConverter<GeoPolygon, String> {
    override fun convertToDatabaseColumn(attribute: GeoPolygon?): String? =
        attribute?.let { polygon -> JSON.writeValueAsString(polygon.vertices.map { listOf(it.latitude, it.longitude) }) }

    override fun convertToEntityAttribute(dbData: String?): GeoPolygon? =
        dbData?.let { json -> GeoPolygon(JSON.readValue(json, Array<DoubleArray>::class.java).map { GeoPoint(it[0], it[1]) }) }

    companion object {
        private val JSON: JsonMapper = JsonMapper.builder().build()
    }
}
