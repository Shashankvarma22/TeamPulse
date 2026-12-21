package com.cutm.TeamPulse.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cutm.TeamPulse.data.local.entity.XpTransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface XpTransactionDao {

    /**
     * Insert a transaction.
     *
     * Uses IGNORE conflict strategy so that a duplicate (taskId, rewardType) pair
     * silently does nothing — this is the primary duplicate-award guard for
     * task-completion rewards at the database level.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(transaction: XpTransactionEntity): Long

    /**
     * Observe all XP transactions for a student, newest first.
     */
    @Query("""
        SELECT * FROM xp_transactions
        WHERE studentEmail = :email
        ORDER BY awardedAt DESC
    """)
    fun observeByStudent(email: String): Flow<List<XpTransactionEntity>>

    /**
     * One-shot fetch, newest first — used by teacher's approval-history view.
     */
    @Query("""
        SELECT * FROM xp_transactions
        WHERE studentEmail = :email
        ORDER BY awardedAt DESC
        LIMIT :limit
    """)
    suspend fun getRecentByStudent(email: String, limit: Int = 20): List<XpTransactionEntity>

    /**
     * All transactions for a project (teacher analytics).
     */
    @Query("""
        SELECT * FROM xp_transactions
        WHERE projectId = :projectId
        ORDER BY awardedAt DESC
    """)
    fun observeByProject(projectId: String): Flow<List<XpTransactionEntity>>

    /**
     * Check if a task-completion reward already exists (duplicate guard query).
     */
    @Query("""
        SELECT COUNT(*) FROM xp_transactions
        WHERE taskId = :taskId AND rewardType = :rewardType
    """)
    suspend fun countByTaskAndType(taskId: String, rewardType: String): Int

    @Query("DELETE FROM xp_transactions WHERE studentEmail = :email")
    suspend fun deleteByStudent(email: String)
}
