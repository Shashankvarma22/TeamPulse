package com.cutm.TeamPulse.domain.model

import com.cutm.TeamPulse.data.local.entity.StudentProgressEntity

/**
 * Domain model for student gamification progress.
 *
 * Includes joined [displayName] from StudentEntity for leaderboard display.
 *
 * Badge semantics:
 *  hasTaskMasterBadge     – ≥10 approved tasks
 *  hasFirstStepBadge      – first approved task
 *  hasDeadlineHeroBadge   – 5 on-time approved tasks
 *  hasCenturyClubBadge    – ≥1000 XP earned
 *  hasConsistencyStarBadge – 7-day streak
 *  hasCollaboratorBadge   – ≥20 verified contributions (sync layer)
 *  hasCommunicatorBadge   – ≥5 peer feedbacks (sync layer)
 *  hasMvpBadge            – top-3 at evaluation period end (teacher-triggered)
 */
data class StudentProgress(
    val studentEmail: String,
    val displayName: String,
    val totalXp: Int,
    val tasksCompleted: Int,
    val level: Int = 1,

    // Streaks
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val lastActivityDateMs: Long? = null,

    val onTimeTaskCount: Int = 0,

    // Badges
    val hasTaskMasterBadge: Boolean = false,
    val hasFirstStepBadge: Boolean = false,
    val hasDeadlineHeroBadge: Boolean = false,
    val hasCenturyClubBadge: Boolean = false,
    val hasConsistencyStarBadge: Boolean = false,
    val hasCollaboratorBadge: Boolean = false,
    val hasCommunicatorBadge: Boolean = false,
    val hasMvpBadge: Boolean = false,

    // Progress counters for locked-badge display
    val contributionCount: Int = 0,
    val peerFeedbackCount: Int = 0,
) {
    /** XP needed to reach the next level; null at max level. */
    val xpForNextLevel: Int? get() = StudentProgressEntity.xpForNextLevel(totalXp)

    /** XP threshold for the current level. */
    val xpForCurrentLevel: Int
        get() = StudentProgressEntity.LEVEL_THRESHOLDS.getOrElse(level - 1) { 0 }

    /** Progress within the current level band [0.0 – 1.0]. */
    val levelProgress: Float
        get() {
            val next = xpForNextLevel ?: return 1f
            val current = xpForCurrentLevel
            val band = next - current
            return if (band <= 0) 1f else (totalXp - current).toFloat() / band
        }
}
