package com.cutm.TeamPulse.ui.teacher

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cutm.TeamPulse.domain.model.TaskAssignment
import com.cutm.TeamPulse.domain.model.TaskStatus
import com.cutm.TeamPulse.domain.model.Team
import com.cutm.TeamPulse.domain.model.Student
import com.cutm.TeamPulse.domain.repository.AuthRepository
import com.cutm.TeamPulse.domain.repository.TaskRepository
import com.cutm.TeamPulse.domain.repository.TeamRepository
import com.cutm.TeamPulse.domain.repository.StudentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class TeacherTaskData(
    val task: TaskAssignment,
    val daysUntilDue: Int
)

@HiltViewModel
class TeacherTaskListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val taskRepository: TaskRepository,
    private val teamRepository: TeamRepository,
    private val studentRepository: StudentRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val projectId: String = savedStateHandle.get<String>("projectId") ?: ""

    /** Cached teacher session — collected once, used for audit trail. */
    private val userSession: StateFlow<com.cutm.TeamPulse.domain.model.UserSession?> =
        authRepository.observeSession()
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val availableTeams: StateFlow<List<Team>> = teamRepository.observeTeams(projectId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val teamName: StateFlow<String?> = availableTeams
        .map { teams -> 
            when (teams.size) {
                0 -> null
                1 -> teams.first().teamName
                else -> "${teams.size} Teams"
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val tasks: StateFlow<List<TeacherTaskData>> = taskRepository.observeTasksForProject(projectId)
        .map { tasks ->
            val currentTime = System.currentTimeMillis()
            tasks.map { task ->
                val daysUntil = ((task.dueDate - currentTime) / (1000 * 60 * 60 * 24)).toInt()
                TeacherTaskData(task = task, daysUntilDue = daysUntil)
            }.sortedWith(
                compareBy<TeacherTaskData> { it.task.status.ordinal }
                    .thenBy { it.daysUntilDue }
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /** Tasks awaiting teacher approval — shown in a highlighted section. */
    val pendingApprovalTasks: StateFlow<List<TeacherTaskData>> = tasks
        .map { all -> all.filter { it.task.status == com.cutm.TeamPulse.domain.model.TaskStatus.PENDING_APPROVAL } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun createTask(
        title: String,
        description: String,
        teamId: String,
        dueDate: Long,
        assigneeEmail: String = "",
        xpReward: Int = 0,
    ) {
        viewModelScope.launch {
            val team = availableTeams.value.find { it.teamId == teamId } ?: return@launch

            if (assigneeEmail.isNotEmpty() && assigneeEmail !in team.memberEmails) {
                android.util.Log.e("TeacherTaskListViewModel", "Assignee $assigneeEmail not in team ${team.teamId}")
                return@launch
            }

            val task = TaskAssignment(
                taskId = UUID.randomUUID().toString(),
                teamId = teamId,
                projectId = projectId,
                assigneeEmail = assigneeEmail,
                title = title,
                description = description,
                weight = 1.0f,
                dueDate = dueDate,
                status = TaskStatus.TODO,
                localDirty = true,
                lastModifiedLocal = System.currentTimeMillis(),
                remoteRowIndex = null,
                xpReward = xpReward,
            )

            taskRepository.createTask(task)
        }
    }

    fun updateTask(
        taskId: String,
        title: String,
        description: String,
        dueDate: Long,
        status: TaskStatus,
        teamId: String,
        projectId: String,
        assigneeEmail: String,
        weight: Float,
        remoteRowIndex: Int?,
        xpReward: Int = 0,
    ) {
        viewModelScope.launch {
            val task = TaskAssignment(
                taskId = taskId,
                teamId = teamId,
                projectId = projectId,
                assigneeEmail = assigneeEmail,
                title = title,
                description = description,
                weight = weight,
                dueDate = dueDate,
                status = status,
                localDirty = true,
                lastModifiedLocal = System.currentTimeMillis(),
                remoteRowIndex = remoteRowIndex,
                xpReward = xpReward,
            )

            taskRepository.updateTask(task)
        }
    }

    /** Approve a student's submission → awards XP and sets status to DONE. */
    fun approveTask(taskId: String) {
        viewModelScope.launch {
            val teacherEmail = userSession.value?.email ?: ""
            taskRepository.approveTask(taskId, approvedByEmail = teacherEmail)
        }
    }

    /** Reject a student's submission → reverts to IN_PROGRESS, no XP awarded. */
    fun rejectTask(taskId: String, feedback: String = "") {
        viewModelScope.launch {
            val teacherEmail = userSession.value?.email ?: ""
            taskRepository.rejectTask(taskId, feedback = feedback, rejectedByEmail = teacherEmail)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            taskRepository.deleteTask(taskId)
        }
    }

    fun getTeamMembers(teamId: String) = studentRepository.observeStudentsByTeam(teamId)
}
