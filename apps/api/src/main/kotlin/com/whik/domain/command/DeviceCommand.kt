package com.whik.domain.command

import com.whik.support.error.ErrorCode
import com.whik.support.error.WhikException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.Duration
import java.time.Instant

/** 서버가 기기에 보내는 명령 하나. 기기가 폴링으로 가져가고 결과를 응답한다 */
@Entity
@Table(name = "device_commands")
class DeviceCommand private constructor(
    deviceId: Long,
    rentalId: Long?,
    type: CommandType,
    speedLimitKmh: Int?,
    requestedAt: Instant,
    expiresAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0L
        protected set

    @Column(nullable = false, updatable = false)
    var deviceId: Long = deviceId
        protected set

    @Column(updatable = false)
    var rentalId: Long? = rentalId
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    var type: CommandType = type
        protected set

    /** SET_SPEED_LIMIT의 제한 속도. null이면 제한 해제 */
    @Column(updatable = false)
    var speedLimitKmh: Int? = speedLimitKmh
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: CommandStatus = CommandStatus.PENDING
        protected set

    @Column(nullable = false, updatable = false)
    var requestedAt: Instant = requestedAt
        protected set

    var sentAt: Instant? = null
        protected set

    var completedAt: Instant? = null
        protected set

    @Column(nullable = false, updatable = false)
    var expiresAt: Instant = expiresAt
        protected set

    /** 낙관적 락. 기기 응답과 시간 초과 배치가 동시에 처리하면 나중 커밋이 실패한다 (결과가 커밋 순서에 따라 덮어써지지 않게) */
    @Version
    var version: Long = 0L
        protected set

    fun isDeliverableAt(at: Instant): Boolean = status.isOpen() && at.isBefore(expiresAt)

    fun markSent(at: Instant) {
        if (status == CommandStatus.PENDING) {
            status = CommandStatus.SENT
            sentAt = at
        }
    }

    /**
     * 기기 응답. 이미 끝난 명령에 다시 응답하면 무시하고 false (멱등).
     * 시간이 지난 명령에 응답하면 거절한다 (잠금 해제가 늦게 성공했다면 기기가 다시 잠가야 한다).
     * @return 이번 응답으로 명령이 끝났으면 true
     */
    fun complete(
        success: Boolean,
        at: Instant,
    ): Boolean {
        if (status == CommandStatus.ACKED || status == CommandStatus.FAILED) return false
        if (status == CommandStatus.EXPIRED || !at.isBefore(expiresAt)) throw WhikException(ErrorCode.COMMAND_EXPIRED)
        status = if (success) CommandStatus.ACKED else CommandStatus.FAILED
        completedAt = at
        return true
    }

    fun expire(at: Instant) {
        check(status.isOpen()) { "끝난 명령이다: $status" }
        status = CommandStatus.EXPIRED
        completedAt = at
    }

    companion object {
        /** 잠금 해제는 이용자가 기다리므로 짧게. 이 서비스의 가정값 */
        val UNLOCK_TIMEOUT: Duration = Duration.ofSeconds(15)

        /** 잠금·속도 제한은 이용자가 기다리지 않는다 */
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(60)

        fun unlock(
            deviceId: Long,
            rentalId: Long,
            at: Instant,
        ): DeviceCommand = DeviceCommand(deviceId, rentalId, CommandType.UNLOCK, null, at, at.plus(UNLOCK_TIMEOUT))

        fun lock(
            deviceId: Long,
            rentalId: Long,
            at: Instant,
        ): DeviceCommand = DeviceCommand(deviceId, rentalId, CommandType.LOCK, null, at, at.plus(DEFAULT_TIMEOUT))

        fun resume(
            deviceId: Long,
            rentalId: Long,
            at: Instant,
        ): DeviceCommand = DeviceCommand(deviceId, rentalId, CommandType.RESUME, null, at, at.plus(UNLOCK_TIMEOUT))

        fun warn(
            deviceId: Long,
            at: Instant,
        ): DeviceCommand = DeviceCommand(deviceId, null, CommandType.WARN, null, at, at.plus(DEFAULT_TIMEOUT))

        fun speedLimit(
            deviceId: Long,
            speedLimitKmh: Int?,
            at: Instant,
        ): DeviceCommand = DeviceCommand(deviceId, null, CommandType.SET_SPEED_LIMIT, speedLimitKmh, at, at.plus(DEFAULT_TIMEOUT))
    }
}
