package com.cutm.TeamPulse.ui.teacher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cutm.TeamPulse.domain.model.Project
import com.cutm.TeamPulse.domain.model.StudentProgress
import com.cutm.TeamPulse.domain.model.TaskAssignment
import com.cutm.TeamPulse.domain.model.Team
import com.cutm.TeamPulse.domain.repository.ProjectRepository
import com.cutm.TeamPulse.domain.repository.TaskRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for [TeacherGamificationFragment].
 *
 * Provides:
 *  - List of all projects (for the project selector chips)
 *  - Teams for the selected project (for per-team leaderboard cards)
 *  - Live leaderboards map for all teams in the selected project
 *  - Tasks for the selected project (for project overview stats)
 *  - Pending approval tasks for the selected project
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TeacherGamificationViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val taskRepository: TaskRepository,
) : ViewModel() {

    /** All projects visible to the signed-in teacher. */
    val projects: StateFlow<List<Project>> = projectRepository.observeProjects()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    /** Currently selected project ID (defaults to first project when list loads). */
    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    /** Teams in the selected project. */
    val teamsForSelectedProject: StateFlow<List<Team>> = _selectedProjectId
        .flatMapLatest { projectId ->
            if (projectId != null) projectRepository.observeTeamsForProject(projectId)
            else flowOf(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    /** Map of teamId -> List<StudentProgress> for all teams in the selected project. */
    val teamLeaderboards: StateFlow<Map<String, List<StudentProgress>>> = teamsForSelectedProject
        .flatMapLatest { teams ->
            if (teams.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val flows = teams.map { team ->
                    projectRepository.observeTeamLeaderboard(team.teamId)
                        .map { leaderboard -> team.teamId to leaderboard }
                }
                combine(flows) { pairs ->
                    pairs.toMap()
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap(),
        )

    /** Tasks in the selected project. */
    val tasksForSelectedProject: StateFlow<List<TaskAssignment>> = _selectedProjectId
        .flatMapLatest { projectId ->
            if (projectId != null) taskRepository.observeTasksForProject(projectId)
            else flowOf(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    init {
        // Auto-select the first project when the list loads
        viewModelScope.launch {
            projects.collect { list ->
                if (_selectedProjectId.value == null && list.isNotEmpty()) {
                    _selectedProjectId.value = list.first().projectId
                }
            }
        }
    }

    fun selectProject(projectId: String) {
        _selectedProjectId.value = projectId
    }

    /**
     * Pending approval tasks for the selected project.
     */
    val pendingApprovalTasks: StateFlow<List<TaskAssignment>> = tasksForSelectedProject
        .map { tasks -> tasks.filter { it.status == com.cutm.TeamPulse.domain.model.TaskStatus.PENDING_APPROVAL } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )
}
