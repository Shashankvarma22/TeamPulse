package com.cutm.TeamPulse.ui.teacher

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.cutm.TeamPulse.R
import com.cutm.TeamPulse.databinding.FragmentTeacherGamificationBinding
import com.cutm.TeamPulse.domain.model.Project
import com.cutm.TeamPulse.domain.model.StudentProgress
import com.cutm.TeamPulse.domain.model.Team
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Dedicated gamification tab for teachers.
 *
 * Shows:
 *  - Project selector chips (one chip per project the teacher owns)
 *  - Per-team leaderboard cards for the selected project
 *  - Top performers summary (top 3 across all teams in the project)
 *  - Pending approval tasks queue
 *
 * All data is loaded from [TeacherGamificationViewModel] which delegates to
 * [ProjectRepository] and [TaskRepository].
 */
@AndroidEntryPoint
class TeacherGamificationFragment : Fragment() {

    private var _binding: FragmentTeacherGamificationBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TeacherGamificationViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTeacherGamificationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        (requireActivity() as AppCompatActivity).setSupportActionBar(binding.toolbar)

        observeViewModel()
    }

    private fun observeViewModel() {
        // Projects → populate chip selector
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.projects.collect { projects ->
                    renderProjectChips(projects)
                }
            }
        }

        // Teams & Leaderboards for selected project → render leaderboard cards + project overview stats
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    viewModel.teamsForSelectedProject,
                    viewModel.teamLeaderboards
                ) { teams, leaderboardsMap -> teams to leaderboardsMap }
                    .collect { (teams, leaderboardsMap) ->
                        renderTeamLeaderboards(teams, leaderboardsMap)
                        renderProjectOverview(viewModel.tasksForSelectedProject.value, teams)
                    }
            }
        }

        // Tasks for selected project → render overview stats + pending approval queue
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tasksForSelectedProject.collect { tasks ->
                    renderProjectOverview(tasks, viewModel.teamsForSelectedProject.value)
                }
            }
        }

        // Pending approval tasks → show queue in Teacher Gamification tab
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.pendingApprovalTasks.collect { pending ->
                    renderPendingApprovalQueue(pending)
                }
            }
        }
    }

    // ── Project Overview ────────────────────────────────────────────────────────

    private fun renderProjectOverview(
        tasks: List<com.cutm.TeamPulse.domain.model.TaskAssignment>,
        teams: List<Team>
    ) {
        val totalTasks = tasks.size
        val completedTasks = tasks.count { it.status == com.cutm.TeamPulse.domain.model.TaskStatus.DONE }
        val pct = if (totalTasks > 0) ((completedTasks.toFloat() / totalTasks) * 100).toInt().coerceIn(0, 100) else 0

        binding.projectProgressPct.text = "$pct%"
        binding.projectCircularProgress.progress = pct
        binding.projectProgressDesc.text = "$completedTasks / $totalTasks tasks completed"
        binding.teamsCountValue.text = teams.size.toString()
        binding.tasksDoneValue.text = completedTasks.toString()
    }

    // ── Project chip selector ──────────────────────────────────────────────────

    private fun renderProjectChips(projects: List<Project>) {
        binding.projectChipGroup.removeAllViews()

        if (projects.isEmpty()) {
            binding.projectSelectorLabel.isVisible = false
            return
        }
        binding.projectSelectorLabel.isVisible = true

        projects.forEach { project ->
            val chip = Chip(requireContext()).apply {
                text = project.name
                isCheckable = true
                isChecked = project.projectId == viewModel.selectedProjectId.value
                setOnClickListener {
                    viewModel.selectProject(project.projectId)
                }
            }
            binding.projectChipGroup.addView(chip)
        }
    }

    // ── Per-team leaderboard cards ─────────────────────────────────────────────

    private fun renderTeamLeaderboards(
        teams: List<Team>,
        leaderboardsMap: Map<String, List<StudentProgress>>
    ) {
        binding.leaderboardTeamsContainer.removeAllViews()

        if (teams.isEmpty()) {
            binding.leaderboardTeamsContainer.addView(
                infoText("No teams in this project yet.")
            )
            renderTopPerformers(emptyList())
            binding.totalProjectXpValue.text = "0"
            binding.topTeamText.text = "Top Team: —"
            return
        }

        // Collect all progress for top-performers summary & total project XP
        val allProgress = leaderboardsMap.values.flatten()
        val sorted = allProgress
            .sortedByDescending { it.totalXp }
            .distinctBy { it.studentEmail }

        renderTopPerformers(sorted)

        val totalXp = sorted.sumOf { it.totalXp }
        binding.totalProjectXpValue.text = totalXp.toString()

        val topStudent = sorted.firstOrNull()
        if (topStudent != null && topStudent.totalXp > 0) {
            binding.topTeamText.text = "Top Performer: ${topStudent.displayName} (${topStudent.totalXp} XP)"
        } else {
            binding.topTeamText.text = "Top Performer: —"
        }

        teams.forEach { team ->
            val leaderboard = leaderboardsMap[team.teamId] ?: emptyList()
            val teamCard = buildTeamLeaderboardCard(team, leaderboard)
            binding.leaderboardTeamsContainer.addView(teamCard)
        }
    }

    /**
     * Build a card for a single team showing its leaderboard.
     */
    private fun buildTeamLeaderboardCard(
        team: Team,
        leaderboard: List<StudentProgress>
    ): View {
        val card = MaterialCardView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
            }
            setCardBackgroundColor(resources.getColor(R.color.surface_elevated, null))
            strokeColor = resources.getColor(R.color.border_accent, null)
            strokeWidth = resources.getDimensionPixelSize(R.dimen.card_stroke_width)
            cardElevation = resources.getDimension(R.dimen.card_elevation)
            radius = resources.getDimension(R.dimen.card_corner_radius)
            val p = resources.getDimensionPixelSize(R.dimen.card_padding)
            setContentPadding(p, p, p, p)
        }

        val content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Team name header
        val titleView = TextView(requireContext()).apply {
            text = team.teamName
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyLarge)
            setTextColor(resources.getColor(R.color.text_primary, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm) }
        }
        content.addView(titleView)

        // Leaderboard rows container
        val rowsContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        if (leaderboard.isEmpty()) {
            rowsContainer.addView(infoText("No XP earned yet"))
        } else {
            val maxLeaderboardXp = leaderboard.maxOfOrNull { it.totalXp }?.coerceAtLeast(100) ?: 100
            val medals = listOf("🏆", "🥈", "🥉")
            leaderboard.forEachIndexed { index, progress ->
                rowsContainer.addView(
                    buildLeaderboardRow(
                        medal = medals.getOrElse(index) { "   " },
                        progress = progress,
                        maxXp = maxLeaderboardXp
                    )
                )
            }
        }

        content.addView(rowsContainer)
        card.addView(content)
        return card
    }

    private fun buildLeaderboardRow(
        medal: String,
        progress: StudentProgress,
        maxXp: Int = 1000
    ): View {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                val v = resources.getDimensionPixelSize(R.dimen.spacing_xs)
                setMargins(0, v, 0, v)
            }
        }

        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val medalView = TextView(requireContext()).apply {
            text = medal
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_size_xl),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val nameLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val nameView = TextView(requireContext()).apply {
            text = progress.displayName
            textSize = 13f
            setTextColor(resources.getColor(R.color.text_primary, null))
        }
        nameLayout.addView(nameView)

        // Badge chips
        val chips = buildString {
            if (progress.hasMvpBadge) append("🌟 ")
            if (progress.hasTaskMasterBadge) append("⭐ TaskMaster  ")
            if (progress.hasFirstStepBadge) append("🎯  ")
            if (progress.hasDeadlineHeroBadge) append("⏰  ")
            if (progress.hasCenturyClubBadge) append("💯  ")
            if (progress.hasConsistencyStarBadge) append("🔥  ")
            if (progress.hasCollaboratorBadge) append("🤝 Collaborator  ")
            if (progress.hasCommunicatorBadge) append("💬 Communicator  ")
        }.trimEnd()

        if (chips.isNotEmpty()) {
            val chipView = TextView(requireContext()).apply {
                text = chips
                textSize = 11f
                setTextColor(resources.getColor(R.color.warning, null))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs) }
            }
            nameLayout.addView(chipView)
        }

        val statsLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.END
        }

        val xpView = TextView(requireContext()).apply {
            text = getString(R.string.leaderboard_xp_format, progress.totalXp)
            textSize = 13f
            setTextColor(resources.getColor(R.color.secondary, null))
            gravity = android.view.Gravity.END
        }

        val tasksView = TextView(requireContext()).apply {
            text = resources.getQuantityString(
                R.plurals.leaderboard_tasks_format,
                progress.tasksCompleted,
                progress.tasksCompleted
            )
            textSize = 11f
            setTextColor(resources.getColor(R.color.text_muted, null))
            gravity = android.view.Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs) }
        }

        statsLayout.addView(xpView)
        statsLayout.addView(tasksView)
        row.addView(medalView)
        row.addView(nameLayout)
        row.addView(statsLayout)
        container.addView(row)

        // SeekBar progress bar with moving thumb dot (left to right)
        val progressPercent = if (maxXp > 0) ((progress.totalXp.toFloat() / maxXp) * 100).toInt().coerceIn(0, 100) else 0
        val progressBar = android.widget.SeekBar(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs)
            }
            max = 100
            this.progress = progressPercent
            val activeColor = resources.getColor(R.color.secondary, null)
            progressTintList = android.content.res.ColorStateList.valueOf(activeColor)
            thumbTintList = android.content.res.ColorStateList.valueOf(activeColor)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(
                resources.getColor(R.color.progress_track, null)
            )
            splitTrack = false
            setPadding(0, 0, 0, 0)
            setOnTouchListener { _, _ -> true }
        }
        container.addView(progressBar)

        return container
    }

    // ── Top performers ─────────────────────────────────────────────────────────

    private fun renderTopPerformers(sorted: List<StudentProgress>) {
        binding.topPerformersContainer.removeAllViews()

        if (sorted.isEmpty()) {
            binding.topPerformersEmpty.isVisible = true
            binding.topPerformersContainer.addView(binding.topPerformersEmpty)
            return
        }

        binding.topPerformersEmpty.isVisible = false
        val maxTopXp = sorted.maxOfOrNull { it.totalXp }?.coerceAtLeast(100) ?: 100
        val medals = listOf("🏆", "🥈", "🥉")
        sorted.take(3).forEachIndexed { index, progress ->
            binding.topPerformersContainer.addView(
                buildLeaderboardRow(
                    medal = medals.getOrElse(index) { "   " },
                    progress = progress,
                    maxXp = maxTopXp
                )
            )
        }
    }

    // ── Pending Approval Queue (Teacher Gamification view) ─────────────────────

    /**
     * Renders a compact queue of PENDING_APPROVAL tasks in the Teacher Gamification tab.
     * The section header contains a count badge. Each row shows student email, task title,
     * XP reward, and a quick-action Review button that routes to [TeacherTaskListFragment].
     */
    private fun renderPendingApprovalQueue(
        pending: List<com.cutm.TeamPulse.domain.model.TaskAssignment>
    ) {
        val container = view?.findViewWithTag<LinearLayout>("pending_approval_container") ?: return

        container.removeAllViews()

        if (pending.isEmpty()) {
            container.addView(infoText("No tasks awaiting approval"))
            return
        }

        pending.forEach { task ->
            val xpLabel = if (task.xpReward > 0) "${task.xpReward} XP"
                          else "${(task.weight * 10).toInt()} XP (auto)"

            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    val v = resources.getDimensionPixelSize(R.dimen.spacing_sm)
                    setMargins(0, v, 0, v)
                }
            }

            val infoLayout = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val titleView = TextView(requireContext()).apply {
                text = task.title
                textSize = 13f
                setTextColor(resources.getColor(R.color.text_primary, null))
                setTypeface(null, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val subView = TextView(requireContext()).apply {
                text = "${task.assigneeEmail}  ·  $xpLabel"
                textSize = 11f
                setTextColor(resources.getColor(R.color.text_muted, null))
            }
            infoLayout.addView(titleView)
            infoLayout.addView(subView)

            val viewBtn = com.google.android.material.button.MaterialButton(requireContext()).apply {
                text = "Review"
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    resources.getDimensionPixelSize(R.dimen.button_height)
                )
                insetTop = 0; insetBottom = 0
                // Navigate to the task list for this project so the teacher can approve there
                setOnClickListener {
                    val project = viewModel.selectedProjectId.value ?: return@setOnClickListener
                    val projectName = viewModel.projects.value
                        .find { it.projectId == project }?.name ?: "Project"
                    try {
                        val bundle = android.os.Bundle().apply {
                            putString("projectId", project)
                            putString("projectName", projectName)
                        }
                        findNavController()
                            .navigate(R.id.action_teacherGamification_to_taskList, bundle)
                    } catch (e: Exception) {
                        android.util.Log.w("TeacherGamification", "Nav to task list failed: ${e.message}")
                    }
                }
            }

            row.addView(infoLayout)
            row.addView(viewBtn)
            container.addView(row)
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private fun infoText(text: String) = TextView(requireContext()).apply {
        this.text = text
        textSize = 13f
        setTextColor(resources.getColor(R.color.text_muted, null))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
