package com.cutm.TeamPulse.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Teacher-issued recognition for a student.
 *
 * Recognition is distinct from earned badges and does not automatically
 * alter the student's XP balance unless the teacher also adds an XP award
 * (which creates a separate [XpTransactionEntity] row).
 */
@Entity(tableName = "teacher_recognitions")
data class TeacherRecognitionEntity(
    @PrimaryKey
    val recognitionId: String,            // UUID

    val studentEmail: String,
    val teacherEmail: String,

    /**
     * Category chosen by the teacher.
     * One of: OUTSTANDING_CONTRIBUTOR, MOST_IMPROVED, EXCELLENT_TEAMWORK,
     *         CONSISTENT_PERFORMER, DEADLINE_CHAMPION, CUSTOM
     */
    val category: String,

    /** Free-text reason entered by the teacher. */
    val reason: String,

    /** Optional bonus XP granted alongside the recognition (0 = no bonus). */
    val bonusXp: Int = 0,

    val projectId: String?,
    val teamId: String?,

    /** Epoch-ms when the recognition was issued. */
    val issuedAt: Long,

    val localDirty: Boolean = true,
) {
    companion object {
        const val OUTSTANDING_CONTRIBUTOR = "Outstanding Contributor"
        const val MOST_IMPROVED           = "Most Improved"
        const val EXCELLENT_TEAMWORK      = "Excellent Teamwork"
        const val CONSISTENT_PERFORMER    = "Consistent Performer"
        const val DEADLINE_CHAMPION       = "Deadline Champion"
        const val CUSTOM                  = "Custom"

        val CATEGORIES = listOf(
            OUTSTANDING_CONTRIBUTOR,
            MOST_IMPROVED,
            EXCELLENT_TEAMWORK,
            CONSISTENT_PERFORMER,
            DEADLINE_CHAMPION,
            CUSTOM,
        )
    }
}
