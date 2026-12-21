package com.cutm.TeamPulse.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Auditable record of every XP award.
 *
 * One row is inserted inside the same Room transaction as the XP balance update,
 * so the two are always consistent.  The [taskId] + [rewardType] combination acts
 * as a natural uniqueness key for task-completion rewards: if a row already exists
 * for a given taskId with type TASK_COMPLETION, any retry silently does nothing
 * (enforced by the IGNORE conflict strategy on the DAO insert).
 */
@Entity(
    tableName = "xp_transactions",
    foreignKeys = [
        ForeignKey(
            entity = StudentEntity::class,
            parentColumns = ["studentEmail"],
            childColumns = ["studentEmail"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["studentEmail"]),
        Index(value = ["taskId", "rewardType"], unique = true)   // duplicate-award guard
    ]
)
data class XpTransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** Student who received the XP. */
    val studentEmail: String,

    /** Task that triggered the award; null for non-task rewards. */
    val taskId: String?,

    /** XP awarded (positive) or deducted (negative for reversals). */
    val xpAmount: Int,

    /** Human-readable category — see [RewardType] constants. */
    val rewardType: String,

    /** Short reason displayed in history (e.g. task title, badge name). */
    val reason: String,

    /** Teacher who approved/issued the reward; null for automatic awards. */
    val approvedByEmail: String?,

    /** Epoch-ms when the transaction was recorded. */
    val awardedAt: Long,

    /** Project context for filtering. */
    val projectId: String?,

    /** Team context for filtering. */
    val teamId: String?,
) {
    companion object {
        const val TASK_COMPLETION  = "TASK_COMPLETION"
        const val MILESTONE        = "MILESTONE"
        const val BADGE_BONUS      = "BADGE_BONUS"
        const val RECOGNITION      = "RECOGNITION"
        const val REVERSAL         = "REVERSAL"
    }
}
