package com.cutm.TeamPulse.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.cutm.TeamPulse.data.local.TeamPulseDatabase
import com.cutm.TeamPulse.data.local.dao.StudentDao
import com.cutm.TeamPulse.data.local.dao.StudentProgressDao
import com.cutm.TeamPulse.data.local.dao.SyncQueueDao
import com.cutm.TeamPulse.data.local.dao.TaskAssignmentDao
import com.cutm.TeamPulse.data.local.dao.XpTransactionDao
import com.cutm.TeamPulse.data.local.entity.StudentProgressEntity
import com.cutm.TeamPulse.data.local.entity.TaskAssignmentEntity
import com.cutm.TeamPulse.data.local.entity.SyncQueueEntity
import com.cutm.TeamPulse.data.local.entity.XpTransactionEntity
import com.cutm.TeamPulse.data.mapper.toDomain
import com.cutm.TeamPulse.domain.model.TaskAssignment
import com.cutm.TeamPulse.domain.model.TaskStatus
import com.cutm.TeamPulse.domain.model.SyncOperationType
import com.cutm.TeamPulse.domain.model.SyncQueueStatus
import com.cutm.TeamPulse.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Calendar
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepositoryImpl @Inject constructor(
    private val taskAssignmentDao: TaskAssignmentDao,
    private val studentDao: StudentDao,
    private val studentProgressDao: StudentProgressDao,
    private val xpTransactionDao: XpTransactionDao,
    private val syncQueueDao: SyncQueueDao,
    private val database: TeamPulseDatabase,
    private val moshi: com.squareup.moshi.Moshi,
) : TaskRepository {

    override fun observeTasksForTeam(teamId: String): Flow<List<TaskAssignment>> =
        taskAssignmentDao.observeByTeam(teamId).map { it.map { e -> e.toDomain() } }

    override fun observeTasksForStudent(email: String): Flow<List<TaskAssignment>> =
        taskAssignmentDao.observeByAssignee(email).map { it.map { e -> e.toDomain() } }

    override fun observeTasksForProject(projectId: String): Flow<List<TaskAssignment>> =
        taskAssignmentDao.observeByProject(projectId).map { it.map { e -> e.toDomain() } }

    override suspend fun updateTaskStatus(taskId: String, status: TaskStatus) {
        applyTaskUpdate(
            taskId = taskId,
            updateFields = { current ->
                current.copy(
                    status = status,
                    rejectionFeedback = if (status == TaskStatus.PENDING_APPROVAL) null
                                        else current.rejectionFeedback,
                    localDirty = true,
                    lastModifiedLocal = System.currentTimeMillis(),
                )
            }
        )
    }

    override suspend fun createTask(task: TaskAssignment) {
        val entity = TaskAssignmentEntity(
            taskId = task.taskId,
            teamId = task.teamId,
            projectId = task.projectId,
            assigneeEmail = task.assigneeEmail,
            title = task.title,
            description = task.description,
            weight = task.weight,
            dueDate = task.dueDate,
            status = task.status,
            hasEverBeenCompleted = false,
            localDirty = true,
            lastModifiedLocal = System.currentTimeMillis(),
            remoteRowIndex = null,
            xpReward = task.xpReward,
            rejectionFeedback = null,
            approvedAt = null,
        )
        taskAssignmentDao.upsert(entity)
        enqueueSync(SyncOperationType.APPEND, entity)
    }

    override suspend fun updateTask(task: TaskAssignment) {
        applyTaskUpdate(
            taskId = task.taskId,
            updateFields = { current ->
                current.copy(
                    teamId = task.teamId,
                    projectId = task.projectId,
                    assigneeEmail = task.assigneeEmail,
                    title = task.title,
                    description = task.description,
                    weight = task.weight,
                    dueDate = task.dueDate,
                    status = task.status,
                    xpReward = task.xpReward,
                    localDirty = true,
                    lastModifiedLocal = System.currentTimeMillis(),
                    remoteRowIndex = task.remoteRowIndex,
                )
            }
        )
    }

    /**
     * Teacher approves a PENDING_APPROVAL task.
     *
     * Atomically:
     *  1. Sets status → DONE and [hasEverBeenCompleted] = true
     *  2. Records [approvedAt] timestamp
     *  3. Awards XP (if not already awarded for this task)
     *  4. Inserts an [XpTransactionEntity] (IGNORE on duplicate = idempotent)
     *  5. Updates level, streak, badges, milestone counters
     *
     * @param approvedByEmail Teacher email for the audit trail.
     */
    override suspend fun approveTask(taskId: String, approvedByEmail: String) {
        applyTaskUpdate(
            taskId = taskId,
            updateFields = { current ->
                current.copy(
                    status = TaskStatus.DONE,
                    rejectionFeedback = null,
                    approvedAt = System.currentTimeMillis(),
                    localDirty = true,
                    lastModifiedLocal = System.currentTimeMillis(),
                )
            },
            approvedByEmail = approvedByEmail.ifBlank { null },
        )
    }

    /**
     * Teacher rejects a submission.
     * Status reverts to IN_PROGRESS; [rejectionFeedback] is stored.
     * No XP is awarded.
     */
    override suspend fun rejectTask(taskId: String, feedback: String, rejectedByEmail: String) {
        applyTaskUpdate(
            taskId = taskId,
            updateFields = { current ->
                current.copy(
                    status = TaskStatus.IN_PROGRESS,
                    rejectionFeedback = feedback.trim().ifBlank { null },
                    localDirty = true,
                    lastModifiedLocal = System.currentTimeMillis(),
                )
            }
        )
    }

    override suspend fun deleteTask(taskId: String) {
        taskAssignmentDao.deleteById(taskId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Core transactional update
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Unified update helper.  Reads the current DB state, applies [updateFields],
     * enforces the `hasEverBeenCompleted` guard, persists, enqueues sync,
     * and (if this is the first DONE transition) triggers XP processing.
     */
    private suspend fun applyTaskUpdate(
        taskId: String,
        updateFields: (TaskAssignmentEntity) -> TaskAssignmentEntity,
        approvedByEmail: String? = null,
    ) {
        database.withTransaction {
            val current = taskAssignmentDao.getById(taskId) ?: return@withTransaction
            val updated = updateFields(current)

            val wasDone = current.status == TaskStatus.DONE
            val isNowDone = updated.status == TaskStatus.DONE
            val justApprovedFirstTime = !wasDone && isNowDone && !current.hasEverBeenCompleted

            val final = if (justApprovedFirstTime) {
                updated.copy(hasEverBeenCompleted = true)
            } else {
                updated.copy(hasEverBeenCompleted = current.hasEverBeenCompleted)
            }

            taskAssignmentDao.upsert(final)
            enqueueSync(SyncOperationType.UPDATE, final)

            if (justApprovedFirstTime && final.assigneeEmail.isNotEmpty()) {
                processApprovalReward(
                    task = final,
                    approvedByEmail = approvedByEmail,
                )
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // XP award + badge + level + streak + milestone processing
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Called inside an existing Room transaction immediately after the task is
     * persisted with status = DONE.  This is the sole path that mutates XP.
     *
     * Idempotency: The [XpTransactionEntity] insert uses IGNORE on the
     * (taskId, rewardType) unique index, so a retry or sync replay silently skips
     * the insert without rolling back the transaction.  The `hasEverBeenCompleted`
     * flag on the task provides an additional outer guard.
     */
    private suspend fun processApprovalReward(
        task: TaskAssignmentEntity,
        approvedByEmail: String?,
    ) {
        val studentEmail = task.assigneeEmail

        // Verify student still exists (prevents FK violation)
        val student = studentDao.getByEmailSync(studentEmail) ?: run {
            Log.w(TAG, "Skipping XP: student $studentEmail not found")
            return
        }

        // ── Calculate base XP ────────────────────────────────────
        val baseXp = when {
            task.xpReward > 0       -> task.xpReward
            task.weight > 0f        -> (task.weight * 10).toInt()
            else                    -> 10
        }

        val now = System.currentTimeMillis()
        val wasOnTime = task.approvedAt?.let { it <= task.dueDate } ?: (now <= task.dueDate)

        // ── Get or create progress record ─────────────────────────
        val prev = studentProgressDao.getByEmail(studentEmail)
            ?: StudentProgressEntity(
                studentEmail = studentEmail,
                lastModifiedLocal = now,
            )

        val newTasksCompleted = prev.tasksCompleted + 1
        val newTotalXp        = prev.totalXp + baseXp
        val newOnTime         = if (wasOnTime) prev.onTimeTaskCount + 1 else prev.onTimeTaskCount

        // ── Milestone bonus XP ────────────────────────────────────
        var milestoneXp = 0
        val milestoneReason = StringBuilder()

        when (newTasksCompleted) {
            1  -> { milestoneXp += 25;  milestoneReason.append("First approved task bonus") }
            5  -> { milestoneXp += 100; milestoneReason.append("5 tasks milestone bonus") }
            10 -> { milestoneXp += 200; milestoneReason.append("10 tasks milestone bonus") }
        }

        val totalNewXp   = newTotalXp + milestoneXp
        val newLevel     = StudentProgressEntity.levelForXp(totalNewXp)

        // ── Streak ────────────────────────────────────────────────
        val todayMidnight = midnightUtcMs(now)
        val prevLastDay   = prev.lastActivityDateMs
        val (newStreak, newLongest) = calcStreak(
            prevStreak   = prev.currentStreak,
            prevLongest  = prev.longestStreak,
            prevLastDay  = prevLastDay,
            today        = todayMidnight,
        )

        // ── Badge checks ──────────────────────────────────────────
        val taskMaster    = prev.hasTaskMasterBadge      || newTasksCompleted >= StudentProgressEntity.TASK_MASTER_THRESHOLD
        val firstStep     = prev.hasFirstStepBadge       || newTasksCompleted >= 1
        val deadlineHero  = prev.hasDeadlineHeroBadge    || newOnTime >= StudentProgressEntity.DEADLINE_HERO_THRESHOLD
        val centuryClub   = prev.hasCenturyClubBadge     || totalNewXp >= StudentProgressEntity.CENTURY_CLUB_XP_THRESHOLD
        val consistency   = prev.hasConsistencyStarBadge || newStreak >= StudentProgressEntity.CONSISTENCY_STAR_DAYS

        // ── Persist updated progress ──────────────────────────────
        val updated = prev.copy(
            totalXp              = totalNewXp,
            tasksCompleted       = newTasksCompleted,
            level                = newLevel,
            currentStreak        = newStreak,
            longestStreak        = newLongest,
            lastActivityDateMs   = todayMidnight,
            onTimeTaskCount      = newOnTime,
            hasTaskMasterBadge      = taskMaster,
            hasFirstStepBadge       = firstStep,
            hasDeadlineHeroBadge    = deadlineHero,
            hasCenturyClubBadge     = centuryClub,
            hasConsistencyStarBadge = consistency,
            lastModifiedLocal    = now,
            localDirty           = true,
        )
        studentProgressDao.upsert(updated)

        // ── XP transaction record (base XP) ──────────────────────
        xpTransactionDao.insert(
            XpTransactionEntity(
                studentEmail   = studentEmail,
                taskId         = task.taskId,
                xpAmount       = baseXp,
                rewardType     = XpTransactionEntity.TASK_COMPLETION,
                reason         = "Task approved: ${task.title}",
                approvedByEmail = approvedByEmail,
                awardedAt      = now,
                projectId      = task.projectId,
                teamId         = task.teamId,
            )
        )

        // ── Milestone transaction record ──────────────────────────
        if (milestoneXp > 0) {
            xpTransactionDao.insert(
                XpTransactionEntity(
                    studentEmail   = studentEmail,
                    taskId         = task.taskId,
                    xpAmount       = milestoneXp,
                    rewardType     = XpTransactionEntity.MILESTONE,
                    reason         = milestoneReason.toString(),
                    approvedByEmail = approvedByEmail,
                    awardedAt      = now,
                    projectId      = task.projectId,
                    teamId         = task.teamId,
                )
            )
        }

        Log.d(TAG, "Approved: +$baseXp XP (milestone +$milestoneXp) → $studentEmail" +
                " total=${updated.totalXp} lvl=${updated.level} streak=${updated.currentStreak}")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    /** Returns midnight UTC epoch-ms for the day containing [epochMs]. */
    private fun midnightUtcMs(epochMs: Long): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun calcStreak(
        prevStreak: Int,
        prevLongest: Int,
        prevLastDay: Long?,
        today: Long,
    ): Pair<Int, Int> {
        val yesterday = today - DAY_MS
        val newStreak = when (prevLastDay) {
            null      -> 1                  // first ever activity
            today     -> prevStreak         // already counted today
            yesterday -> prevStreak + 1     // consecutive day
            else      -> 1                  // streak broken
        }
        return newStreak to maxOf(prevLongest, newStreak)
    }

    private suspend fun enqueueSync(op: SyncOperationType, entity: TaskAssignmentEntity) {
        syncQueueDao.insert(
            SyncQueueEntity(
                queueId = 0,
                operationType = op,
                targetTab = "TaskAssignments",
                entityType = "TASK",
                entityId = entity.taskId,
                payloadJson = moshi.adapter(TaskAssignmentEntity::class.java).toJson(entity),
                retryCount = 0,
                createdAt = System.currentTimeMillis(),
                status = SyncQueueStatus.PENDING
            )
        )
    }

    companion object {
        private const val TAG    = "TaskRepository"
        private const val DAY_MS = 24 * 60 * 60 * 1_000L
    }
}
