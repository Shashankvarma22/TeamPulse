package com.cutm.TeamPulse.domain.model

enum class TaskStatus {
    TODO,
    IN_PROGRESS,
    /**
     * Student submitted the task for review.
     * XP is NOT yet awarded. Teacher must approve (→ DONE) or reject (→ IN_PROGRESS).
     */
    PENDING_APPROVAL,
    DONE,
}
