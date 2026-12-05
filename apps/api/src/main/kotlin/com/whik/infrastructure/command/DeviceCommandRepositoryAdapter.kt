package com.whik.infrastructure.command

import com.whik.domain.command.CommandStatus
import com.whik.domain.command.DeviceCommand
import com.whik.domain.command.DeviceCommandRepository
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class DeviceCommandRepositoryAdapter(
    private val jpa: DeviceCommandJpaRepository,
) : DeviceCommandRepository {
    override fun save(command: DeviceCommand): DeviceCommand = jpa.save(command)

    override fun findByIdAndDeviceId(
        id: Long,
        deviceId: Long,
    ): DeviceCommand? = jpa.findByIdAndDeviceId(id, deviceId)

    override fun findById(id: Long): DeviceCommand? = jpa.findById(id).orElse(null)

    override fun findDeliverable(
        deviceId: Long,
        at: Instant,
    ): List<DeviceCommand> = jpa.findByDeviceIdAndStatusInAndExpiresAtAfterOrderByIdAsc(deviceId, OPEN, at)

    override fun findOverdueIds(
        at: Instant,
        limit: Int,
    ): List<Long> = jpa.findOverdueIds(OPEN, at, PageRequest.of(0, limit))

    companion object {
        private val OPEN = listOf(CommandStatus.PENDING, CommandStatus.SENT)
    }
}
