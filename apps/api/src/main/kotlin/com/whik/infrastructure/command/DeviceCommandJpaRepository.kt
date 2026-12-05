package com.whik.infrastructure.command

import com.whik.domain.command.CommandStatus
import com.whik.domain.command.DeviceCommand
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface DeviceCommandJpaRepository : JpaRepository<DeviceCommand, Long> {
    fun findByIdAndDeviceId(
        id: Long,
        deviceId: Long,
    ): DeviceCommand?

    fun findByDeviceIdAndStatusInAndExpiresAtAfterOrderByIdAsc(
        deviceId: Long,
        statuses: Collection<CommandStatus>,
        at: Instant,
    ): List<DeviceCommand>

    @Query("select c.id from DeviceCommand c where c.status in :statuses and c.expiresAt <= :at order by c.id")
    fun findOverdueIds(
        statuses: Collection<CommandStatus>,
        at: Instant,
        pageable: Pageable,
    ): List<Long>
}
