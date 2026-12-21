package com.cutm.TeamPulse.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cutm.TeamPulse.domain.model.TaskStatus

@Entity(tableName = "task_assignments")
data class TaskAssignmentEntity(
    @PrimaryKey val taskId: String,
    val teamId: String,
    val projectId: String,
    val assigneeEmail: String,
    val title: String,
    val description: String,
    val weight: Float,
    val dueDate: Long,
    val status: TaskStatus,
    /**
     * One-time XP guard: set to true on the first DONE (approved) transition.
     * Prevents re-awarding XP if the teacher accidentally approves again or
     * if a sync retry re-delivers an approval event.
     */
    val hasEverBeenCompleted: Boolean = false,
    val localDirty: Boolean,
    val lastModifiedLocal: Long,
    val remoteRowIndex: Int?,
    /**
     * Teacher-set XP reward for this task.
     * 0 = use the default formula (weight × 10, minimum 10).
     * Positive value = award exactly this many XP on approval.
     */
    val xpReward: Int = 0,
    /**
     * Feedback message from the teacher when rejecting a submission.
     * Null when not yet reviewed or after a successful approval.
     * Cleared when student resubmits (status → PENDING_APPROVAL again).
     */
    val rejectionFeedback: String? = null,
    /**
     * Epoch-ms when the teacher approved or rejected the task.
     * Used for streak and on-time calculations.
     */
    val approvedAt: Long? = null,
)
