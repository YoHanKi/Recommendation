package com.whik.domain.operation

/** OPEN → ASSIGNED (운영자 배정) → DONE */
enum class TaskStatus {
    OPEN,
    ASSIGNED,
    DONE,
    ;

    fun isOpen(): Boolean = this == OPEN || this == ASSIGNED

    companion object {
        val OPEN_STATUSES: Set<TaskStatus> = setOf(OPEN, ASSIGNED)
    }
}
