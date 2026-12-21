package com.cutm.TeamPulse.domain.repository

import com.cutm.TeamPulse.core.network.ApiResult
import com.cutm.TeamPulse.domain.model.Project
import com.cutm.TeamPulse.domain.model.StudentProgress
import com.cutm.TeamPulse.domain.model.Team
import kotlinx.coroutines.flow.Flow

interface ProjectRepository {

    fun observeProjects(): Flow<List<Project>>

    fun observeProject(projectId: String): Flow<Project?>

    suspend fun createProject(
        projectId: String,
        name: String,
        teacherEmail: String,
        dueDate: Long,
        spreadsheetId: String,
        driveFolderId: String
    ): ApiResult<Unit>

    /**
     * Observe all teams for a specific project
     */
    fun observeTeamsForProject(projectId: String): Flow<List<Team>>

    /**
     * Create a new team within a project
     *
     * @param teamId Unique team identifier (UUID)
     * @param projectId Parent project ID
     * @param teamName Team name (1-100 chars)
     * @return ApiResult.Success on success, ApiResult.Error on failure
     */
    suspend fun createTeam(
        teamId: String,
        projectId: String,
        teamName: String
    ): ApiResult<Unit>

    /**
     * Delete a team. Tasks assigned to team members will become stale assignees.
     */
    suspend fun deleteTeam(teamId: String): ApiResult<Unit>

    /**
     * Delete a project and cascade to all teams and tasks.
     * @return ApiResult.Success if deleted, ApiResult.Error if session expired or operation failed
     */
    suspend fun deleteProject(projectId: String): ApiResult<Unit>

    /**
     * Get the count of teams in a project (for deletion confirmation)
     */
    suspend fun getTeamCount(projectId: String): Int

    /**
     * Get the count of tasks in a project (for deletion confirmation)
     */
    suspend fun getTaskCount(projectId: String): Int

    /**
     * Add a member to a team.
     * Creates StudentEntity and updates TeamEntity.memberEmails atomically.
     *
     * @param teamId Team to add member to
     * @param projectId Project the team belongs to
     * @param studentEmail Student's email address
     * @param displayName Student's display name
     * @return ApiResult.Success on success, ApiResult.Error if duplicate or team not found
     */
    suspend fun addMemberToTeam(
        teamId: String,
        projectId: String,
        studentEmail: String,
        displayName: String
    ): ApiResult<Unit>

    /**
     * Remove a member from a team.
     * Deletes StudentEntity and updates TeamEntity.memberEmails atomically.
     * Tasks assigned to the member become stale assignees.
     *
     * @param teamId Team to remove member from
     * @param studentEmail Student's email address
     * @return ApiResult.Success on success, ApiResult.Error if team not found
     */
    suspend fun removeMemberFromTeam(
        teamId: String,
        studentEmail: String
    ): ApiResult<Unit>

    /**
     * Check if an email is already a member of a team.
     *
     * @param teamId Team to check
     * @param email Email to check
     * @return true if email is in team.memberEmails, false otherwise
     */
    suspend fun isEmailInTeam(
        teamId: String,
        email: String
    ): Boolean

    /**
     * Phase 1: Pull projects/teams/students from shared Google Sheets → Room (read-only sync).
     * Data is filtered by the currently signed-in teacher's email.
     * 
     * @param spreadsheetId Deprecated — no longer used (kept for signature compatibility)
     * @return Success if sync completed, Error with message if failed
     */
    suspend fun syncFromSheets(spreadsheetId: String): ApiResult<Unit>

    /**
     * Get leaderboard for a team: students ordered by XP descending, then tasks completed
     * descending, then email ascending for deterministic tie-breaking.
     *
     * Returns an empty list if no progress records exist (students with 0 XP are not shown
     * unless they have a progress record).
     *
     * @param teamId Team to query
     * @return List of [StudentProgress] sorted by rank (highest XP first)
     */
    suspend fun getTeamLeaderboard(teamId: String): List<StudentProgress>

    /**
     * Observe leaderboard for a team as a Flow, updating whenever progress changes.
     * Suitable for student-facing dashboards that should reflect live data.
     *
     * @param teamId Team to observe
     */
    fun observeTeamLeaderboard(teamId: String): kotlinx.coroutines.flow.Flow<List<StudentProgress>>

    /**
     * Get the gamification progress record for a single student.
     * Returns null if the student has not yet completed any tasks.
     *
     * @param studentEmail Student's email
     */
    suspend fun getStudentProgress(studentEmail: String): StudentProgress?

    /**
     * Observe the gamification progress record for a single student as a Flow.
     * Useful for the student's own dashboard (XP, badges, rank).
     *
     * @param studentEmail Student's email
     */
    fun observeStudentProgress(studentEmail: String): kotlinx.coroutines.flow.Flow<StudentProgress?>

    /**
     * Observe XP transaction history for a student, newest first.
     * Used by the Student Gamification tab to show an auditable reward log.
     *
     * @param studentEmail Student's email
     */
    fun observeXpHistory(studentEmail: String): kotlinx.coroutines.flow.Flow<List<com.cutm.TeamPulse.data.local.entity.XpTransactionEntity>>
}
