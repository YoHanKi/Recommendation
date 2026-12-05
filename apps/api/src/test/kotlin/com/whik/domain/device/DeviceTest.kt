package com.whik.domain.device

import com.whik.domain.common.GeoBounds
import com.whik.domain.common.GeoPoint
import com.whik.support.error.ErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.Instant

class DeviceTest {
    private val here = GeoPoint(37.5665, 126.9780)
    private val t0 = Instant.parse("2026-12-05T00:00:00Z")

    @Test
    fun `대여 중인 기기는 다시 대여할 수 없다`() {
        val device = Device.register("S1", here, 80, t0)
        device.startRental()

        assertThatThrownBy { device.startRental() }.extracting("errorCode").isEqualTo(ErrorCode.DEVICE_NOT_RENTABLE)
    }

    @Test
    fun `대여 중 배터리가 기준 아래로 떨어지면 반납 후 LOW_BATTERY가 된다`() {
        val device = Device.register("S1", here, 80, t0)
        device.startRental()

        device.applyReport(here, 10, t0.plusSeconds(60))
        assertThat(device.status).isEqualTo(DeviceStatus.IN_USE)

        device.endRental(here, t0)
        assertThat(device.status).isEqualTo(DeviceStatus.LOW_BATTERY)
    }

    @Test
    fun `충전되어 기준 이상이 되면 다시 대여할 수 있다`() {
        val device = Device.register("S1", here, 10, t0)
        assertThat(device.isRentable()).isFalse()

        device.applyReport(here, Device.LOW_BATTERY_THRESHOLD, t0.plusSeconds(60))

        assertThat(device.isRentable()).isTrue()
    }

    @Test
    fun `같은 시각이거나 이른 보고는 무시한다`() {
        val device = Device.register("S1", here, 80, t0)
        assertThat(device.applyReport(here, 70, t0.plusSeconds(10))).isTrue()

        assertThat(device.applyReport(here, 60, t0.plusSeconds(10))).isFalse()
        assertThat(device.applyReport(here, 60, t0.plusSeconds(5))).isFalse()
        assertThat(device.batteryLevel).isEqualTo(70)
    }

    @Test
    fun `반경을 감싸는 사각형은 원을 포함한다`() {
        val bounds = GeoBounds.around(here, 300.0)
        val east = GeoPoint(here.latitude, bounds.maxLongitude)
        val north = GeoPoint(bounds.maxLatitude, here.longitude)

        assertThat(here.distanceMetersTo(east)).isCloseTo(300.0, within(1.0))
        assertThat(here.distanceMetersTo(north)).isCloseTo(300.0, within(1.0))
    }
}
