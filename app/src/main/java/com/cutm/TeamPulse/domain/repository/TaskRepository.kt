package com.cutm.TeamPulse.domain.repository

import com.cutm.TeamPulse.domain.model.TaskAssignment
import com.cutm.TeamPulse.domain.model.TaskStatus
import kotlinx.coroutines.flow.Flow

interface TaskRepository {

    fun observeTasksForTeam(teamId: String): Flow<List<TaskAssignment>>

    fun observeTasksForProject(projectId: String): Flow<List<TaskAssignment>>

    fun observeTasksForStudent(email: String): Flow<List<TaskAssignment>>

    suspend fun updateTaskStatus(taskId: String, status: TaskStatus)

    suspend fun createTask(task: TaskAssignment)

    suspend fun updateTask(task: TaskAssignment)

    suspend fun deleteTask(taskId: String)

    /**
     * Teacher approves a PENDING_APPROVAL task → sets DONE and awards XP.
     * This is the only path that awards task-completion XP.
     *
     * @param approvedByEmail Teacher email recorded in the XP audit trail.
     */
    suspend fun approveTask(taskId: String, approvedByEmail: String = "")

    /**
     * Teacher rejects a submission → reverts to IN_PROGRESS.
     * Stores [feedback] as [TaskAssignment.rejectionFeedback] visible to the student.
     * No XP is awarded.
     */
    suspend fun rejectTask(taskId: String, feedback: String = "", rejectedByEmail: String = "")
}
