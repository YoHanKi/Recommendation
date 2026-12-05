package com.whik.domain.zone

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 구멍 없는 단순 다각형 (꼭짓점은 위경도). 자기 교차 검사는 하지 않는다.
 *
 * 포함 판정은 경도를 x, 위도를 y로 보는 평면 계산이다. 수 km 크기의 도시 구역에서는 지구 곡률 오차를 무시한다.
 * 날짜변경선을 걸치는 다각형과 극지방은 다루지 않는다.
 */
class GeoPolygon(
    vertices: List<GeoPoint>,
) {
    /** 마지막 꼭짓점이 첫 꼭짓점과 같으면(닫힌 고리 표기) 뺀다 */
    val vertices: List<GeoPoint> = if (vertices.size > 1 && vertices.first() == vertices.last()) vertices.dropLast(1) else vertices

    init {
        require(this.vertices.size >= 3) { "다각형은 꼭짓점이 3개 이상이어야 한다" }
    }

    fun bounds(): GeoBounds =
        GeoBounds(
            vertices.minOf { it.latitude },
            vertices.maxOf { it.latitude },
            vertices.minOf { it.longitude },
            vertices.maxOf { it.longitude },
        )

    /**
     * 점이 다각형 안(경계 포함)에 있는가.
     *
     * Ray casting: 점에서 오른쪽(+x)으로 반직선을 그어 변과 만나는 횟수가 홀수면 안이다. 꼭짓점 n개에 O(n).
     * 변의 한쪽 끝은 포함하고 다른 쪽 끝은 빼는 조건 `(yi > y) != (yj > y)`로, 반직선이 꼭짓점을 지날 때 두 번 세는 문제를 피한다.
     * 경계 위의 점은 ray casting 결과가 흔들리므로 먼저 따로 판정한다.
     */
    fun contains(point: GeoPoint): Boolean {
        if (isOnBoundary(point)) return true
        val x = point.longitude
        val y = point.latitude
        var inside = false
        var j = vertices.lastIndex
        for (i in vertices.indices) {
            val xi = vertices[i].longitude
            val yi = vertices[i].latitude
            val xj = vertices[j].longitude
            val yj = vertices[j].latitude
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    private fun isOnBoundary(point: GeoPoint): Boolean =
        vertices.indices.any { i -> isOnSegment(point, vertices[i], vertices[(i + 1) % vertices.size]) }

    /** 세 점이 한 직선 위(외적 ≈ 0)이고, 점이 두 끝점이 만드는 사각형 안에 있으면 선분 위다 */
    private fun isOnSegment(
        p: GeoPoint,
        a: GeoPoint,
        b: GeoPoint,
    ): Boolean {
        val cross = (b.longitude - a.longitude) * (p.latitude - a.latitude) - (b.latitude - a.latitude) * (p.longitude - a.longitude)
        if (abs(cross) > EPSILON) return false
        return p.longitude in min(a.longitude, b.longitude)..max(a.longitude, b.longitude) &&
            p.latitude in min(a.latitude, b.latitude)..max(a.latitude, b.latitude)
    }

    override fun equals(other: Any?): Boolean = other is GeoPolygon && other.vertices == vertices

    override fun hashCode(): Int = vertices.hashCode()

    override fun toString(): String = "GeoPolygon(${vertices.size} vertices)"

    companion object {
        /** 외적 허용 오차 (도² 단위). 1e-12는 이 위도에서 대략 수 cm² 수준이다 */
        private const val EPSILON = 1e-12
    }
}
