package com.cutm.TeamPulse.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.cutm.TeamPulse.core.dispatchers.DispatcherProvider
import com.cutm.TeamPulse.core.network.ApiResult
import com.cutm.TeamPulse.data.local.TeamPulseDatabase
import com.cutm.TeamPulse.data.local.dao.ProjectDao
import com.cutm.TeamPulse.data.local.dao.StudentDao
import com.cutm.TeamPulse.data.local.dao.StudentProgressDao
import com.cutm.TeamPulse.data.local.dao.SyncQueueDao
import com.cutm.TeamPulse.data.local.dao.TaskAssignmentDao
import com.cutm.TeamPulse.data.local.dao.TeamDao
import com.cutm.TeamPulse.data.local.dao.UserSessionDao
import com.cutm.TeamPulse.data.local.entity.ProjectEntity
import com.cutm.TeamPulse.data.local.entity.SyncQueueEntity
import com.cutm.TeamPulse.data.local.entity.TeamEntity
import com.cutm.TeamPulse.data.mapper.toDomain
import com.cutm.TeamPulse.domain.model.Project
import com.cutm.TeamPulse.domain.model.ProjectStatus
import com.cutm.TeamPulse.domain.model.StudentProgress
import com.cutm.TeamPulse.domain.model.SyncOperationType
import com.cutm.TeamPulse.domain.model.SyncQueueStatus
import com.cutm.TeamPulse.domain.model.Team
import com.cutm.TeamPulse.domain.repository.ProjectRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProjectRepositoryImpl @Inject constructor(
    private val projectDao: ProjectDao,
    private val teamDao: TeamDao,
    private val taskDao: TaskAssignmentDao,
    private val syncQueueDao: SyncQueueDao,
    private val sessionDao: UserSessionDao,
    private val studentDao: com.cutm.TeamPulse.data.local.dao.StudentDao,
    private val studentProgressDao: StudentProgressDao,
    private val xpTransactionDao: com.cutm.TeamPulse.data.local.dao.XpTransactionDao,
    private val database: TeamPulseDatabase,
    private val dispatchers: DispatcherProvider,
    private val syncRepository: com.cutm.TeamPulse.domain.repository.SyncRepository,
    private val moshi: com.squareup.moshi.Moshi,
) : ProjectRepository {

    override fun observeProjects(): Flow<List<Project>> {
        return projectDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun observeProject(projectId: String): Flow<Project?> {
        return projectDao.observeById(projectId).map { entity ->
            entity?.toDomain()
        }
    }

    override suspend fun createProject(
        projectId: String,
        name: String,
        teacherEmail: String,
        dueDate: Long,
        spreadsheetId: String,
        driveFolderId: String
    ): ApiResult<Unit> {
        return try {
            val currentTime = System.currentTimeMillis()
            val entity = ProjectEntity(
                projectId = projectId,
                name = name,
                teacherEmail = teacherEmail,
                spreadsheetId = spreadsheetId,
                driveFolderId = driveFolderId,
                startDate = currentTime,
                dueDate = dueDate,
                status = ProjectStatus.ACTIVE,
                githubRepo = null,
                localDirty = true, // New project not yet synced
                lastModifiedLocal = currentTime,
                lastSyncedAt = null
            )
            projectDao.upsert(entity)
            
            // Enqueue sync operation for new project (FIX 1: serialize full entity)
            syncQueueDao.insert(
                SyncQueueEntity(
                    queueId = 0,
                    operationType = SyncOperationType.APPEND,
                    targetTab = "Projects",
                    entityType = "PROJECT",
                    entityId = entity.projectId,
                    payloadJson = moshi.adapter(ProjectEntity::class.java).toJson(entity),
                    retryCount = 0,
                    createdAt = System.currentTimeMillis(),
                    status = SyncQueueStatus.PENDING
                )
            )
            
            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to create project", e)
            ApiResult.Error(e.message ?: "Failed to create project")
        }
    }

    override fun observeTeamsForProject(projectId: String): Flow<List<Team>> {
        return teamDao.observeByProject(projectId).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun createTeam(
        teamId: String,
        projectId: String,
        teamName: String
    ): ApiResult<Unit> = withContext(dispatchers.io) {
        try {
            val now = System.currentTimeMillis()

            val teamEntity = TeamEntity(
                teamId = teamId,
                projectId = projectId,
                teamName = teamName,
                memberEmails = emptyList(), // Empty on creation
                createdAt = now,
                localDirty = true,
                lastModifiedLocal = now
            )

            teamDao.upsert(teamEntity)

            // Enqueue sync (FIX 1: serialize full entity, not empty string)
            syncQueueDao.insert(
                SyncQueueEntity(
                    queueId = 0, // Auto-generated
                    operationType = SyncOperationType.APPEND,
                    targetTab = "Teams",
                    entityType = "TEAM",
                    entityId = teamId,
                    payloadJson = moshi.adapter(TeamEntity::class.java).toJson(teamEntity),
                    retryCount = 0,
                    createdAt = now,
                    status = SyncQueueStatus.PENDING
                )
            )

            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to create team", e)
            ApiResult.Error("Failed to create team: ${e.message}")
        }
    }

    override suspend fun deleteTeam(teamId: String): ApiResult<Unit> = withContext(dispatchers.io) {
        try {
            // Verify session
            val session = sessionDao.getActive()
                ?: return@withContext ApiResult.Error("Session expired")

            // Delete team locally (single operation, no transaction needed)
            teamDao.deleteById(teamId)

            // TODO (future): Queue sync operation to delete from Google Sheets
            // syncQueueDao.enqueue(SyncOperation.DELETE_TEAM, teamId)

            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to delete team", e)
            ApiResult.Error("Failed to delete team")
        }
    }

    override suspend fun deleteProject(projectId: String): ApiResult<Unit> = withContext(dispatchers.io) {
        try {
            // Verify session
            val session = sessionDao.getActive()
            if (session == null) {
                return@withContext ApiResult.Error("Session expired")
            }

            // Cascade delete in ATOMIC TRANSACTION
            database.withTransaction {
                // 1. Get all teams in project
                val teams = teamDao.getByProjectSync(projectId)

                // 2. Delete all tasks for each team
                teams.forEach { team ->
                    taskDao.deleteByTeam(team.teamId)
                }

                // 3. Delete all students in those teams
                teams.forEach { team ->
                    team.memberEmails.forEach { email ->
                        studentDao.deleteByEmail(email)
                    }
                }

                // 4. Delete all teams
                teamDao.deleteByProject(projectId)

                // 5. Delete project
                projectDao.deleteById(projectId)
            }
            // All deletes succeed atomically or none do - no partial state possible

            // TODO (future): Queue sync operations to delete from Google Sheets
            // syncQueueDao.enqueue(SyncOperation.DELETE_PROJECT, projectId)

            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to delete project", e)
            ApiResult.Error("Failed to delete project")
        }
    }

    override suspend fun getTeamCount(projectId: String): Int = withContext(dispatchers.io) {
        return@withContext try {
            teamDao.getByProjectSync(projectId).size
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to get team count", e)
            0
        }
    }

    override suspend fun getTaskCount(projectId: String): Int = withContext(dispatchers.io) {
        return@withContext try {
            val teams = teamDao.getByProjectSync(projectId)
            var totalTasks = 0
            teams.forEach { team ->
                // Need to count tasks per team
                // Using a query would be more efficient, but this works with existing DAO
                val tasks = taskDao.getByTeamSync(team.teamId)
                totalTasks += tasks.size
            }
            totalTasks
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to get task count", e)
            0
        }
    }

    override suspend fun addMemberToTeam(
        teamId: String,
        projectId: String,
        studentEmail: String,
        displayName: String
    ): ApiResult<Unit> = withContext(dispatchers.io) {
        try {
            val team = teamDao.getById(teamId)
                ?: return@withContext ApiResult.Error("Team not found")

            // Check duplicate in target team
            if (studentEmail in team.memberEmails) {
                return@withContext ApiResult.Error("Student already in this team")
            }

            // Check if email exists in ANY team in this project
            val existingStudent = studentDao.getByEmailSync(studentEmail)
            if (existingStudent != null && existingStudent.projectId == projectId) {
                return@withContext ApiResult.Error("Student already in another team")
            }

            val now = System.currentTimeMillis()

            // Create student entity
            val student = com.cutm.TeamPulse.data.local.entity.StudentEntity(
                studentEmail = studentEmail,
                displayName = displayName,
                teamId = teamId,
                projectId = projectId,
                joinedAt = now,
                localDirty = true
            )

            // Update team entity
            val updatedTeam = team.copy(
                memberEmails = team.memberEmails + studentEmail,
                localDirty = true,
                lastModifiedLocal = now
            )

            // ATOMIC TRANSACTION: Both operations must succeed or both fail
            database.withTransaction {
                studentDao.upsert(student)
                teamDao.upsert(updatedTeam)
                
                // Enqueue sync operations for both student creation and team member list update
                // Student creation
                syncQueueDao.insert(
                    SyncQueueEntity(
                        queueId = 0,
                        operationType = SyncOperationType.APPEND,
                        targetTab = "Students",
                        entityType = "STUDENT",
                        entityId = student.studentEmail,
                        payloadJson = moshi.adapter(com.cutm.TeamPulse.data.local.entity.StudentEntity::class.java).toJson(student),
                        retryCount = 0,
                        createdAt = now,
                        status = SyncQueueStatus.PENDING
                    )
                )
                
                // Team member list update
                syncQueueDao.insert(
                    SyncQueueEntity(
                        queueId = 0,
                        operationType = SyncOperationType.UPDATE,
                        targetTab = "Teams",
                        entityType = "TEAM",
                        entityId = updatedTeam.teamId,
                        payloadJson = moshi.adapter(TeamEntity::class.java).toJson(updatedTeam),
                        retryCount = 0,
                        createdAt = now,
                        status = SyncQueueStatus.PENDING
                    )
                )
            }

            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to add member", e)
            ApiResult.Error("Failed to add member")
        }
    }

    override suspend fun removeMemberFromTeam(
        teamId: String,
        studentEmail: String
    ): ApiResult<Unit> = withContext(dispatchers.io) {
        try {
            val team = teamDao.getById(teamId)
                ?: return@withContext ApiResult.Error("Team not found")

            val now = System.currentTimeMillis()

            // Update team entity (remove email from list)
            val updatedTeam = team.copy(
                memberEmails = team.memberEmails - studentEmail,
                localDirty = true,
                lastModifiedLocal = now
            )

            // ATOMIC TRANSACTION: Both operations must succeed or both fail
            database.withTransaction {
                studentDao.deleteByEmail(studentEmail)
                teamDao.upsert(updatedTeam)
                
                // Enqueue sync operations for student deletion and team member list update
                // Student deletion
                syncQueueDao.insert(
                    SyncQueueEntity(
                        queueId = 0,
                        operationType = SyncOperationType.DELETE,
                        targetTab = "Students",
                        entityType = "STUDENT",
                        entityId = studentEmail,
                        payloadJson = "", // DELETE operations don't need payload
                        retryCount = 0,
                        createdAt = now,
                        status = SyncQueueStatus.PENDING
                    )
                )
                
                // Team member list update
                syncQueueDao.insert(
                    SyncQueueEntity(
                        queueId = 0,
                        operationType = SyncOperationType.UPDATE,
                        targetTab = "Teams",
                        entityType = "TEAM",
                        entityId = updatedTeam.teamId,
                        payloadJson = moshi.adapter(TeamEntity::class.java).toJson(updatedTeam),
                        retryCount = 0,
                        createdAt = now,
                        status = SyncQueueStatus.PENDING
                    )
                )
            }

            ApiResult.Success(Unit)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "Failed to remove member", e)
            ApiResult.Error("Failed to remove member")
        }
    }

    override suspend fun isEmailInTeam(teamId: String, email: String): Boolean = withContext(dispatchers.io) {
        val team = teamDao.getById(teamId) ?: return@withContext false
        return@withContext email in team.memberEmails
    }

    override suspend fun syncFromSheets(spreadsheetId: String): ApiResult<Unit> = withContext(dispatchers.io) {
        return@withContext try {
            // Verify session
            val session = sessionDao.getActive()
            if (session == null) {
                return@withContext ApiResult.Error("Session expired")
            }

            // Delegate to SyncRepository with teacher email for filtering
            syncRepository.pullFromSheets(teacherEmail = session.email)
        } catch (e: Exception) {
            Log.e("ProjectRepository", "syncFromSheets failed", e)
            ApiResult.Error("Sync failed: ${e.message}")
        }
    }

    // ============================================================
    // GAMIFICATION: Leaderboard and Student Progress
    // ============================================================

    /**
     * One-shot leaderboard fetch for a team.
     * Returns students with progress records, joined with display names.
     * Students with 0 XP who have never completed a task are not shown
     * (no progress record exists for them yet).
     */
    override suspend fun getTeamLeaderboard(teamId: String): List<StudentProgress> =
        withContext(dispatchers.io) {
            try {
                buildLeaderboard(teamId)
            } catch (e: Exception) {
                Log.e("ProjectRepository", "Failed to get team leaderboard for team $teamId", e)
                emptyList()
            }
        }

    /**
     * Live-observing leaderboard for a team, backed by Room's Flow.
     * Re-emits automatically whenever any student's XP or badge changes.
     */
    override fun observeTeamLeaderboard(teamId: String): Flow<List<StudentProgress>> {
        return studentProgressDao.observeByTeamOrderedByXp(teamId).map { progressEntities ->
            try {
                val students = studentDao.getByTeamSync(teamId)
                progressEntities.mapNotNull { progress ->
                    val student = students.find { it.studentEmail == progress.studentEmail }
                    if (student != null) {
                        StudentProgress(
                            studentEmail = progress.studentEmail,
                            displayName = student.displayName,
                            totalXp = progress.totalXp,
                            tasksCompleted = progress.tasksCompleted,
                            level = progress.level,
                            currentStreak = progress.currentStreak,
                            longestStreak = progress.longestStreak,
                            lastActivityDateMs = progress.lastActivityDateMs,
                            onTimeTaskCount = progress.onTimeTaskCount,
                            hasTaskMasterBadge = progress.hasTaskMasterBadge,
                            hasFirstStepBadge = progress.hasFirstStepBadge,
                            hasDeadlineHeroBadge = progress.hasDeadlineHeroBadge,
                            hasCenturyClubBadge = progress.hasCenturyClubBadge,
                            hasConsistencyStarBadge = progress.hasConsistencyStarBadge,
                            hasCollaboratorBadge = progress.hasCollaboratorBadge,
                            hasCommunicatorBadge = progress.hasCommunicatorBadge,
                            hasMvpBadge = progress.hasMvpBadge,
                            contributionCount = progress.contributionCount,
                            peerFeedbackCount = progress.peerFeedbackCount
                        )
                    } else {
                        null // orphaned progress record — student deleted
                    }
                }
            } catch (e: Exception) {
                Log.e("ProjectRepository", "Error mapping leaderboard flow for team $teamId", e)
                emptyList()
            }
        }
    }

    /** Build leaderboard list from DAO records + student name join. */
    private suspend fun buildLeaderboard(teamId: String): List<StudentProgress> {
        val progressEntities = studentProgressDao.getByTeamOrderedByXp(teamId)
        val students = studentDao.getByTeamSync(teamId)
        return progressEntities.mapNotNull { progress ->
            val student = students.find { it.studentEmail == progress.studentEmail }
            if (student != null) {
                StudentProgress(
                    studentEmail = progress.studentEmail,
                    displayName = student.displayName,
                    totalXp = progress.totalXp,
                    tasksCompleted = progress.tasksCompleted,
                    level = progress.level,
                    currentStreak = progress.currentStreak,
                    longestStreak = progress.longestStreak,
                    lastActivityDateMs = progress.lastActivityDateMs,
                    onTimeTaskCount = progress.onTimeTaskCount,
                    hasTaskMasterBadge = progress.hasTaskMasterBadge,
                    hasFirstStepBadge = progress.hasFirstStepBadge,
                    hasDeadlineHeroBadge = progress.hasDeadlineHeroBadge,
                    hasCenturyClubBadge = progress.hasCenturyClubBadge,
                    hasConsistencyStarBadge = progress.hasConsistencyStarBadge,
                    hasCollaboratorBadge = progress.hasCollaboratorBadge,
                    hasCommunicatorBadge = progress.hasCommunicatorBadge,
                    hasMvpBadge = progress.hasMvpBadge,
                    contributionCount = progress.contributionCount,
                    peerFeedbackCount = progress.peerFeedbackCount
                )
            } else {
                null // orphaned progress record
            }
        }
    }

    /**
     * One-shot fetch of a single student's gamification progress.
     * Returns null if the student has not yet completed any tasks.
     */
    override suspend fun getStudentProgress(studentEmail: String): StudentProgress? =
        withContext(dispatchers.io) {
            try {
                val progress = studentProgressDao.getByEmail(studentEmail) ?: return@withContext null
                val student = studentDao.getByEmailSync(studentEmail) ?: return@withContext null
                StudentProgress(
                    studentEmail = progress.studentEmail,
                    displayName = student.displayName,
                    totalXp = progress.totalXp,
                    tasksCompleted = progress.tasksCompleted,
                    level = progress.level,
                    currentStreak = progress.currentStreak,
                    longestStreak = progress.longestStreak,
                    lastActivityDateMs = progress.lastActivityDateMs,
                    onTimeTaskCount = progress.onTimeTaskCount,
                    hasTaskMasterBadge = progress.hasTaskMasterBadge,
                    hasFirstStepBadge = progress.hasFirstStepBadge,
                    hasDeadlineHeroBadge = progress.hasDeadlineHeroBadge,
                    hasCenturyClubBadge = progress.hasCenturyClubBadge,
                    hasConsistencyStarBadge = progress.hasConsistencyStarBadge,
                    hasCollaboratorBadge = progress.hasCollaboratorBadge,
                    hasCommunicatorBadge = progress.hasCommunicatorBadge,
                    hasMvpBadge = progress.hasMvpBadge,
                    contributionCount = progress.contributionCount,
                    peerFeedbackCount = progress.peerFeedbackCount
                )
            } catch (e: Exception) {
                Log.e("ProjectRepository", "Failed to get student progress for $studentEmail", e)
                null
            }
        }

    /**
     * Live-observing student progress for a single student.
     * Re-emits whenever XP/badges change (e.g. after task completion).
     * Returns null emission when no record exists yet.
     */
    override fun observeStudentProgress(studentEmail: String): Flow<StudentProgress?> {
        return studentProgressDao.observeByEmail(studentEmail).map { progress ->
            if (progress == null) return@map null
            try {
                val student = studentDao.getByEmailSync(studentEmail) ?: return@map null
                StudentProgress(
                    studentEmail = progress.studentEmail,
                    displayName = student.displayName,
                    totalXp = progress.totalXp,
                    tasksCompleted = progress.tasksCompleted,
                    level = progress.level,
                    currentStreak = progress.currentStreak,
                    longestStreak = progress.longestStreak,
                    lastActivityDateMs = progress.lastActivityDateMs,
                    onTimeTaskCount = progress.onTimeTaskCount,
                    hasTaskMasterBadge = progress.hasTaskMasterBadge,
                    hasFirstStepBadge = progress.hasFirstStepBadge,
                    hasDeadlineHeroBadge = progress.hasDeadlineHeroBadge,
                    hasCenturyClubBadge = progress.hasCenturyClubBadge,
                    hasConsistencyStarBadge = progress.hasConsistencyStarBadge,
                    hasCollaboratorBadge = progress.hasCollaboratorBadge,
                    hasCommunicatorBadge = progress.hasCommunicatorBadge,
                    hasMvpBadge = progress.hasMvpBadge,
                    contributionCount = progress.contributionCount,
                    peerFeedbackCount = progress.peerFeedbackCount
                )
            } catch (e: Exception) {
                Log.e("ProjectRepository", "Error mapping progress flow for $studentEmail", e)
                null
            }
        }
    }

    /**
     * Live-observing XP transaction history for a student, newest first.
     * Used by the Student Gamification tab to show an auditable reward log.
     */
    override fun observeXpHistory(studentEmail: String): kotlinx.coroutines.flow.Flow<List<com.cutm.TeamPulse.data.local.entity.XpTransactionEntity>> {
        return xpTransactionDao.observeByStudent(studentEmail)
    }
}
