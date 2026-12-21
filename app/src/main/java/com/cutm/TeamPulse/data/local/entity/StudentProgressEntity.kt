package com.cutm.TeamPulse.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Tracks gamification progress per student (XP, level, badges, streaks, stats).
 *
 * --- XP formula ---
 * XP awarded on teacher approval: xpReward (if > 0) else (weight × 10, min 10).
 *
 * --- Level thresholds (cumulative XP) ---
 * Level 1  →    0 XP
 * Level 2  →  100 XP
 * Level 3  →  250 XP
 * Level 4  →  500 XP
 * Level 5  →  900 XP
 * Level 6  → 1400 XP
 * Level 7  → 2000 XP
 * Level 8  → 2800 XP
 * Level 9  → 3800 XP
 * Level 10 → 5000 XP
 *
 * --- Badge award policies ---
 *
 * TaskMaster        – tasksCompleted >= 10 (fixed)
 * FirstStep         – first approved task (tasksCompleted == 1)
 * DeadlineHero      – onTimeTaskCount >= 5
 * CenturyClub       – totalXp >= 1000
 * ConsistencyStar   – currentStreak >= 7
 * Collaborator      – contributionCount >= 20 (data from sync layer)
 * Communicator      – peerFeedbackCount >= 5 (data from sync layer)
 * MVP               – top-3 leaderboard at evaluation period end (teacher-triggered)
 */
@Entity(
    tableName = "student_progress",
    foreignKeys = [
        ForeignKey(
            entity = StudentEntity::class,
            parentColumns = ["studentEmail"],
            childColumns = ["studentEmail"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["studentEmail"])]
)
data class StudentProgressEntity(
    @PrimaryKey
    val studentEmail: String,

    // ── XP & level ──────────────────────────────────────────────
    val totalXp: Int = 0,
    val tasksCompleted: Int = 0,
    val level: Int = 1,                       // Derived from totalXp; stored for quick display

    // ── Streaks ─────────────────────────────────────────────────
    val currentStreak: Int = 0,               // Consecutive days with a qualifying activity
    val longestStreak: Int = 0,
    /**
     * Epoch-ms of the last day a qualifying activity (task approval) was recorded.
     * Used to determine whether today's activity extends or breaks the streak.
     * Stored as midnight UTC of the relevant calendar day to avoid timezone drift.
     */
    val lastActivityDateMs: Long? = null,

    // ── Performance counters ────────────────────────────────────
    val onTimeTaskCount: Int = 0,             // Approved tasks completed before dueDate

    // ── Badges ──────────────────────────────────────────────────
    val hasTaskMasterBadge: Boolean = false,
    val hasFirstStepBadge: Boolean = false,
    val hasDeadlineHeroBadge: Boolean = false,
    val hasCenturyClubBadge: Boolean = false,
    val hasConsistencyStarBadge: Boolean = false,
    val hasCollaboratorBadge: Boolean = false,
    val hasCommunicatorBadge: Boolean = false,
    val hasMvpBadge: Boolean = false,

    // ── External counters (populated by sync layer) ─────────────
    val contributionCount: Int = 0,
    val peerFeedbackCount: Int = 0,

    /** Epoch-ms when MVP badge was awarded; guards against re-award. */
    val mvpAwardedAt: Long? = null,

    // ── Sync housekeeping ────────────────────────────────────────
    val lastModifiedLocal: Long = System.currentTimeMillis(),
    val localDirty: Boolean = false,
) {
    companion object {
        const val TASK_MASTER_THRESHOLD     = 10
        const val DEADLINE_HERO_THRESHOLD   = 5
        const val CENTURY_CLUB_XP_THRESHOLD = 1_000
        const val CONSISTENCY_STAR_DAYS     = 7
        const val COLLABORATOR_THRESHOLD    = 20
        const val COMMUNICATOR_THRESHOLD    = 5
        const val MVP_RECIPIENTS            = 3

        /** Cumulative XP required to reach each level (index = level - 1). */
        val LEVEL_THRESHOLDS = intArrayOf(0, 100, 250, 500, 900, 1400, 2000, 2800, 3800, 5000)

        fun levelForXp(xp: Int): Int {
            var level = 1
            for (i in LEVEL_THRESHOLDS.indices.reversed()) {
                if (xp >= LEVEL_THRESHOLDS[i]) {
                    level = i + 1
                    break
                }
            }
            return level
        }

        /** XP needed for the next level; returns null at max level. */
        fun xpForNextLevel(xp: Int): Int? {
            val current = levelForXp(xp)
            return if (current >= LEVEL_THRESHOLDS.size) null
            else LEVEL_THRESHOLDS[current]   // index = next level - 1
        }
    }
}
