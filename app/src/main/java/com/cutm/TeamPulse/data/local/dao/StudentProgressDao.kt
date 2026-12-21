package com.cutm.TeamPulse.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cutm.TeamPulse.data.local.entity.StudentProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudentProgressDao {
    
    /**
     * Get progress for a single student (null if not exists) — one-shot suspend.
     */
    @Query("SELECT * FROM student_progress WHERE studentEmail = :email")
    suspend fun getByEmail(email: String): StudentProgressEntity?

    /**
     * Observe progress for a single student as a Flow.
     * Emits null when no record exists; re-emits on every update.
     * Used by the student dashboard to show live XP/badge data.
     */
    @Query("SELECT * FROM student_progress WHERE studentEmail = :email")
    fun observeByEmail(email: String): Flow<StudentProgressEntity?>
    
    /**
     * Get all progress records for students in a team (for leaderboard) — one-shot suspend.
     *
     * Order: XP descending, then tasks completed descending, then email ascending (deterministic ties)
     */
    @Query("""
        SELECT sp.* FROM student_progress sp
        INNER JOIN students s ON sp.studentEmail = s.studentEmail
        WHERE s.teamId = :teamId
        ORDER BY sp.totalXp DESC, sp.tasksCompleted DESC, sp.studentEmail ASC
    """)
    suspend fun getByTeamOrderedByXp(teamId: String): List<StudentProgressEntity>

    /**
     * Observe leaderboard for a team as a Flow, re-emitting on every XP/badge change.
     * Used by student dashboard and teacher project detail to show live rankings.
     *
     * Order: XP descending, then tasks completed descending, then email ascending (deterministic ties)
     */
    @Query("""
        SELECT sp.* FROM student_progress sp
        INNER JOIN students s ON sp.studentEmail = s.studentEmail
        WHERE s.teamId = :teamId
        ORDER BY sp.totalXp DESC, sp.tasksCompleted DESC, sp.studentEmail ASC
    """)
    fun observeByTeamOrderedByXp(teamId: String): Flow<List<StudentProgressEntity>>
    
    /**
     * Insert or replace progress record.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: StudentProgressEntity)
    
    /**
     * Delete progress for a student (cascade when student deleted).
     */
    @Query("DELETE FROM student_progress WHERE studentEmail = :email")
    suspend fun deleteByEmail(email: String)
}
