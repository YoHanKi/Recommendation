package com.whik.domain.device

import com.whik.domain.common.GeoPoint
import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 공유 킥보드·자전거 한 대. 상태 전이 규칙은 모두 이 클래스 안에 있다.
 *
 * ```
 * AVAILABLE ⇄ LOW_BATTERY   (보고된 배터리가 기준 미만/이상)
 * AVAILABLE → IN_USE        (대여)
 * IN_USE → AVAILABLE | LOW_BATTERY (반납, 배터리에 따라)
 * ```
 * MAINTENANCE, LOST는 운영 기능(MVP 이후)에서 쓴다.
 */
@Entity
@Table(name = "devices")
class Device private constructor(
    serialNumber: String,
    position: GeoPoint,
    batteryLevel: Int,
    registeredAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, unique = true, updatable = false)
    var serialNumber: String = serialNumber
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: DeviceStatus = statusFor(batteryLevel)
        protected set

    @Embedded
    var position: GeoPoint = position
        protected set

    @Column(nullable = false)
    var batteryLevel: Int = batteryLevel
        protected set

    var lastReportedAt: Instant? = null
        protected set

    /** 기기에 내려 둔 최고 속도 제한 (km/h). null이면 제한 없음. 감속 구역 판정 결과가 바뀔 때만 명령을 보낸다 */
    var speedLimitKmh: Int? = null
        protected set

    @Column(nullable = false, updatable = false)
    var registeredAt: Instant = registeredAt
        protected set

    /** 마지막으로 대여가 끝난 시각 (없으면 등록 시각). 장기 미대여 판정에 쓴다 */
    @Column(nullable = false)
    var idleSince: Instant = registeredAt
        protected set

    fun isRentable(): Boolean = status == DeviceStatus.AVAILABLE

    fun isInUse(): Boolean = status == DeviceStatus.IN_USE

    fun startRental() {
        if (!isRentable()) throw WhikException(ErrorCode.DEVICE_NOT_RENTABLE)
        status = DeviceStatus.IN_USE
    }

    /** 예약: 다른 사람이 빌리지 못하게 잡아 둔다 */
    fun reserve() {
        if (!isRentable()) throw WhikException(ErrorCode.DEVICE_NOT_RENTABLE)
        status = DeviceStatus.RESERVED
    }

    /** 예약한 회원이 빌린다 */
    fun startReservedRental() {
        check(status == DeviceStatus.RESERVED) { "예약된 기기가 아니다: $status" }
        status = DeviceStatus.IN_USE
    }

    /** 예약 취소·만료 */
    fun releaseReservation() {
        if (status == DeviceStatus.RESERVED) status = statusFor(batteryLevel)
    }

    fun endRental(
        position: GeoPoint,
        at: Instant,
    ) {
        check(status == DeviceStatus.IN_USE) { "대여 중인 기기가 아니다: $status" }
        this.position = position
        status = statusFor(batteryLevel)
        idleSince = at
    }

    /** 잠금 해제 실패·응답 없음으로 대여가 취소됐다. 자리는 그대로, 다시 대여할 수 있게 된다 */
    fun cancelRental() {
        check(status == DeviceStatus.IN_USE) { "대여 중인 기기가 아니다: $status" }
        status = statusFor(batteryLevel)
    }

    /** 잠금 실패·응답 없음. 대여 목록에서 빼고 점검을 기다린다. 이미 다시 대여 중이면 건드리지 않는다 */
    fun markNeedsInspection() {
        if (status == DeviceStatus.AVAILABLE || status == DeviceStatus.LOW_BATTERY) status = DeviceStatus.MAINTENANCE
    }

    /** 고장 신고: 대여 목록에서 빼고 수리를 기다린다. 대여 중이면 대여가 끝난 뒤에 부른다 */
    fun stopForRepair() {
        check(status != DeviceStatus.IN_USE) { "대여 중에는 대여를 중지할 수 없다" }
        status = DeviceStatus.MAINTENANCE
    }

    /** 점검·수리 완료: 다시 대여할 수 있게 한다 (배터리에 따라 AVAILABLE / LOW_BATTERY) */
    fun restoreToService() {
        if (status == DeviceStatus.MAINTENANCE) status = statusFor(batteryLevel)
    }

    /** 배터리 교체 완료 */
    fun swapBattery(level: Int) {
        require(level in 0..100) { "배터리 범위 밖" }
        batteryLevel = level
        if (status == DeviceStatus.AVAILABLE || status == DeviceStatus.LOW_BATTERY) status = statusFor(level)
    }

    /** 재배치 완료: 운영자가 옮긴 위치. 대여 중인 기기는 옮길 수 없다 */
    fun relocate(
        position: GeoPoint,
        at: Instant,
    ) {
        check(status != DeviceStatus.IN_USE) { "대여 중인 기기는 옮길 수 없다" }
        this.position = position
        idleSince = at
    }

    /** 원하는 제한 속도가 지금 내려 둔 값과 다르면 바꾸고 true (명령을 보내야 한다) */
    fun changeSpeedLimit(desiredKmh: Int?): Boolean {
        if (speedLimitKmh == desiredKmh) return false
        speedLimitKmh = desiredKmh
        return true
    }

    /**
     * 기기 보고를 반영한다. 마지막 보고보다 이른 보고(늦게 도착한 보고)는 무시하고 false를 돌려준다.
     * 대여 중에는 상태를 바꾸지 않고 위치·배터리만 갱신한다.
     */
    fun applyReport(
        position: GeoPoint,
        batteryLevel: Int,
        reportedAt: Instant,
    ): Boolean {
        require(batteryLevel in 0..100) { "배터리 범위 밖" }
        lastReportedAt?.let { if (!reportedAt.isAfter(it)) return false }

        this.position = position
        this.batteryLevel = batteryLevel
        this.lastReportedAt = reportedAt
        if (status == DeviceStatus.AVAILABLE || status == DeviceStatus.LOW_BATTERY) status = statusFor(batteryLevel)
        return true
    }

    companion object {
        /** 이 배터리(%) 미만이면 대여하지 않는다. 이 서비스의 가정값. */
        const val LOW_BATTERY_THRESHOLD = 20

        fun register(
            serialNumber: String,
            position: GeoPoint,
            batteryLevel: Int,
            at: Instant,
        ): Device {
            require(batteryLevel in 0..100) { "배터리 범위 밖" }
            return Device(serialNumber, position, batteryLevel, at)
        }

        private fun statusFor(batteryLevel: Int): DeviceStatus =
            if (batteryLevel < LOW_BATTERY_THRESHOLD) DeviceStatus.LOW_BATTERY else DeviceStatus.AVAILABLE
    }
}
