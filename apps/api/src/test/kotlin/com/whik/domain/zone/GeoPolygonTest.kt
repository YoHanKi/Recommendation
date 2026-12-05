package com.whik.domain.zone

import com.whik.domain.common.GeoPoint
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class GeoPolygonTest {
    private fun p(
        lat: Double,
        lng: Double,
    ) = GeoPoint(lat, lng)

    // 위도 37.50~37.51, 경도 127.00~127.01 정사각형
    private val square = GeoPolygon(listOf(p(37.50, 127.00), p(37.50, 127.01), p(37.51, 127.01), p(37.51, 127.00)))

    // ㄷ자(오목) 다각형: 오른쪽이 열린 모양. 가운데 빈 곳(37.504~37.506, 127.004~127.01)은 밖이다
    private val cShape =
        GeoPolygon(
            listOf(
                p(37.500, 127.000), p(37.500, 127.010), p(37.504, 127.010), p(37.504, 127.004),
                p(37.506, 127.004), p(37.506, 127.010), p(37.510, 127.010), p(37.510, 127.000),
            ),
        )

    @Test
    fun `안과 밖`() {
        assertThat(square.contains(p(37.505, 127.005))).isTrue()
        assertThat(square.contains(p(37.515, 127.005))).isFalse()
        assertThat(square.contains(p(37.505, 127.015))).isFalse()
    }

    @Test
    fun `오목한 다각형의 움푹 들어간 곳은 밖이다`() {
        assertThat(cShape.contains(p(37.505, 127.008))).isFalse() // 빈 곳
        assertThat(cShape.contains(p(37.505, 127.002))).isTrue() // 등 부분
        assertThat(cShape.contains(p(37.502, 127.008))).isTrue() // 아래 팔
    }

    @Test
    fun `경계선과 꼭짓점 위는 안이다`() {
        assertThat(square.contains(p(37.50, 127.005))).isTrue() // 아래 변
        assertThat(square.contains(p(37.505, 127.01))).isTrue() // 오른쪽 변
        assertThat(square.contains(p(37.51, 127.00))).isTrue() // 꼭짓점
    }

    @Test
    fun `반직선이 꼭짓점을 정확히 지나도 두 번 세지 않는다`() {
        // 마름모: 점에서 오른쪽으로 그은 반직선이 오른쪽 꼭짓점(37.505, 127.01)을 정확히 지난다
        val diamond = GeoPolygon(listOf(p(37.500, 127.005), p(37.505, 127.010), p(37.510, 127.005), p(37.505, 127.000)))

        assertThat(diamond.contains(p(37.505, 127.005))).isTrue()
        assertThat(diamond.contains(p(37.505, 126.990))).isFalse() // 왼쪽 밖: 반직선이 꼭짓점 두 개를 지난다
    }

    @Test
    fun `닫힌 고리 표기(첫 꼭짓점 반복)는 같은 다각형이다`() {
        val closed = GeoPolygon(square.vertices + square.vertices.first())

        assertThat(closed).isEqualTo(square)
        assertThat(closed.vertices).hasSize(4)
    }

    @Test
    fun `꼭짓점이 3개 미만이면 만들 수 없다`() {
        assertThatThrownBy { GeoPolygon(listOf(p(37.5, 127.0), p(37.6, 127.0))) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `감싸는 사각형`() {
        val bounds = cShape.bounds()

        assertThat(listOf(bounds.minLatitude, bounds.maxLatitude, bounds.minLongitude, bounds.maxLongitude))
            .containsExactly(37.500, 37.510, 127.000, 127.010)
    }
}
