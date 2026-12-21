package com.cutm.TeamPulse.domain.model

data class TaskAssignment(
    val taskId: String,
    val teamId: String,
    val projectId: String,
    val assigneeEmail: String,
    val title: String,
    val description: String,
    val weight: Float,
    val dueDate: Long,
    val status: TaskStatus,
    val hasEverBeenCompleted: Boolean = false,
    val localDirty: Boolean,
    val lastModifiedLocal: Long,
    val remoteRowIndex: Int?,
    /** Teacher-set XP reward; 0 = use weight × 10 formula. */
    val xpReward: Int = 0,
    /** Rejection feedback from the teacher (null if not yet reviewed or approved). */
    val rejectionFeedback: String? = null,
    /** Epoch-ms when the task was approved or rejected. */
    val approvedAt: Long? = null,
)
