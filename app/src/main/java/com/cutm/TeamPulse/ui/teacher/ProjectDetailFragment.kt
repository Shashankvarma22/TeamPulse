package com.cutm.TeamPulse.ui.teacher

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.cutm.TeamPulse.R
import com.cutm.TeamPulse.databinding.FragmentProjectDetailBinding
import com.cutm.TeamPulse.domain.model.Project
import com.cutm.TeamPulse.domain.model.ProjectStatus
import com.cutm.TeamPulse.domain.model.StudentProgress
import com.cutm.TeamPulse.domain.model.Team
import com.cutm.TeamPulse.ui.common.BaseFragment
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@AndroidEntryPoint
class ProjectDetailFragment : BaseFragment<FragmentProjectDetailBinding>(
    FragmentProjectDetailBinding::inflate
) {

    private val viewModel: ProjectDetailViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupToolbar()
        setupCreateTeamButton()
        setupManageTasksButton()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Observe project
                launch {
                    viewModel.project.collect { project ->
                        renderProject(project)
                    }
                }

                // Observe teams
                launch {
                    viewModel.teams.collect { teams ->
                        renderTeams(teams)
                    }
                }

                // Observe member operation results
                launch {
                    viewModel.removeMemberSuccess.collect { message ->
                        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                    }
                }

                launch {
                    viewModel.memberOperationError.collect { errorMessage ->
                        // Show error as Toast (could be improved to use Snackbar)
                        Toast.makeText(requireContext(), errorMessage, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun setupToolbar() {
        // Set this toolbar as the Activity's ActionBar so MenuProvider can attach to it
        (requireActivity() as AppCompatActivity).setSupportActionBar(binding.toolbar)
        
        binding.toolbar.setNavigationOnClickListener {
            findNavController().navigateUp()
        }

        // Add menu provider for delete project action
        requireActivity().addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.menu_project_detail, menu)
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return when (menuItem.itemId) {
                    R.id.action_delete_project -> {
                        val project = viewModel.project.value
                        if (project != null) {
                            showDeleteProjectConfirmation(project)
                        }
                        true
                    }
                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    private fun setupCreateTeamButton() {
        binding.createTeamButton.setOnClickListener {
            val projectId = viewModel.project.value?.projectId ?: return@setOnClickListener
            CreateTeamBottomSheet.newInstance(projectId)
                .show(childFragmentManager, "CreateTeamBottomSheet")
        }
    }

    private fun setupManageTasksButton() {
        binding.manageTasksButton.setOnClickListener {
            val project = viewModel.project.value ?: return@setOnClickListener
            val action = ProjectDetailFragmentDirections
                .actionProjectDetailToTeacherTaskList(
                    projectId = project.projectId,
                    projectName = project.name
                )
            findNavController().navigate(action)
        }
    }

    private fun renderProject(project: Project?) {
        if (project == null) {
            // Project not found or still loading
            return
        }

        val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())

        binding.projectNameText.text = project.name
        binding.projectDueDateText.text = getString(
            R.string.project_detail_due_date,
            dateFormat.format(Date(project.dueDate))
        )
        binding.projectStatusText.text = getString(
            R.string.project_detail_status,
            formatProjectStatus(project.status)
        )
        binding.projectCreatedText.text = getString(
            R.string.project_detail_created,
            dateFormat.format(Date(project.startDate))
        )
        binding.projectGithubText.text = getString(
            R.string.project_detail_github,
            project.githubRepo ?: "[placeholder]"
        )
    }

    private fun renderTeams(teams: List<Team>) {
        // Update section header count
        binding.teamsSectionHeader.text = getString(
            R.string.project_detail_teams_header,
            teams.size
        )

        if (teams.isEmpty()) {
            // Show empty state
            binding.teamsListContainer.isVisible = false
            binding.teamsEmptyState.isVisible = true
        } else {
            // Show team list
            binding.teamsEmptyState.isVisible = false
            binding.teamsListContainer.isVisible = true

            // Clear existing team cards
            binding.teamsListContainer.removeAllViews()

            // Add team cards (with expand state tracking)
            teams.forEach { team ->
                val teamCard = createExpandableTeamCard(team)
                binding.teamsListContainer.addView(teamCard)
            }
        }
    }

    private fun createExpandableTeamCard(team: Team): View {
        val cardView = MaterialCardView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
            }
            // Premium styling
            setCardBackgroundColor(resources.getColor(R.color.surface_elevated, null))
            strokeColor = resources.getColor(R.color.border_accent, null)
            strokeWidth = resources.getDimensionPixelSize(R.dimen.card_stroke_width)
            cardElevation = resources.getDimension(R.dimen.card_elevation)
            radius = resources.getDimension(R.dimen.card_corner_radius)
            val padding = resources.getDimensionPixelSize(R.dimen.card_padding)
            setContentPadding(padding, padding, padding, padding)
        }

        val cardContent = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Header: Team name + member count + chevron + delete icon
        val headerLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val teamInfoLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val teamNameText = TextView(requireContext()).apply {
            text = team.teamName
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyLarge)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val memberCountText = TextView(requireContext()).apply {
            text = if (team.memberEmails.isEmpty()) {
                getString(R.string.project_detail_team_no_members)
            } else {
                getString(R.string.project_detail_team_members, team.memberEmails.size)
            }
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
            setTextColor(resources.getColor(R.color.text_secondary, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        teamInfoLayout.addView(teamNameText)
        teamInfoLayout.addView(memberCountText)

        // Chevron icon (for expand/collapse)
        val chevronIcon = com.google.android.material.button.MaterialButton(
            requireContext(),
            null,
            com.google.android.material.R.attr.materialIconButtonStyle
        ).apply {
            icon = resources.getDrawable(R.drawable.ic_expand_more_24, null)
            val size = (48 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
        }

        // Delete icon button
        val deleteIcon = com.google.android.material.button.MaterialButton(
            requireContext(),
            null,
            com.google.android.material.R.attr.materialIconButtonStyle
        ).apply {
            icon = resources.getDrawable(R.drawable.ic_delete_24, null)
            iconTint = resources.getColorStateList(R.color.error, null)
            val size = (48 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener {
                showDeleteTeamConfirmation(team)
            }
        }

        headerLayout.addView(teamInfoLayout)
        headerLayout.addView(chevronIcon)
        headerLayout.addView(deleteIcon)

        // Member list container (initially collapsed)
        val memberListContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
            }
            visibility = View.GONE
        }

        // Leaderboard section (initially collapsed, populated when expanded)
        val leaderboardContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
            }
            visibility = View.GONE
        }

        cardContent.addView(headerLayout)
        cardContent.addView(memberListContainer)
        cardContent.addView(leaderboardContainer)

        // Toggle expand/collapse
        val toggleExpansion = {
            if (memberListContainer.visibility == View.VISIBLE) {
                // Collapse
                memberListContainer.visibility = View.GONE
                leaderboardContainer.visibility = View.GONE
                chevronIcon.icon = resources.getDrawable(R.drawable.ic_expand_more_24, null)
            } else {
                // Expand
                memberListContainer.visibility = View.VISIBLE
                leaderboardContainer.visibility = View.VISIBLE
                chevronIcon.icon = resources.getDrawable(R.drawable.ic_expand_less_24, null)
                renderMemberList(team, memberListContainer)
                renderLeaderboard(team, leaderboardContainer)
            }
        }

        headerLayout.setOnClickListener { toggleExpansion() }
        chevronIcon.setOnClickListener { toggleExpansion() }

        cardView.addView(cardContent)
        return cardView
    }

    private fun renderMemberList(team: Team, container: LinearLayout) {
        container.removeAllViews()

        // Observe students for this team
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.getTeamMembers(team.teamId).collect { students ->
                    container.removeAllViews()

                    if (students.isEmpty()) {
                        // Show empty state
                        val emptyText = TextView(requireContext()).apply {
                            text = getString(R.string.member_list_empty)
                            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
                            setTextColor(resources.getColor(R.color.text_secondary, null))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                val spacing = resources.getDimensionPixelSize(R.dimen.spacing_md)
                                setMargins(0, spacing, 0, spacing)
                            }
                        }
                        container.addView(emptyText)
                    } else {
                        // Render member rows (sorted alphabetically)
                        students.sortedBy { it.displayName }.forEach { student ->
                            val memberRow = createMemberRow(student, team)
                            container.addView(memberRow)
                        }
                    }

                    // Add Member button
                    val addButton = com.google.android.material.button.MaterialButton(
                        requireContext()
                    ).apply {
                        text = getString(R.string.add_member_button)
                        icon = resources.getDrawable(R.drawable.ic_add_24, null)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm)
                        }
                        setOnClickListener {
                            AddMemberBottomSheet.newInstance(team.teamId, team.teamName)
                                .show(childFragmentManager, "AddMemberBottomSheet")
                        }
                    }
                    container.addView(addButton)
                }
            }
        }
    }

    /**
     * Render the leaderboard (Top Contributors) section for a team card.
     *
     * Displays up to all students with progress records, ordered by XP descending.
     * Shows medal emoji for positions 1-3. Shows "No XP earned yet" if empty.
     * Called when a team card is expanded; refreshes on each expand.
     */
    private fun renderLeaderboard(team: Team, container: LinearLayout) {
        container.removeAllViews()

        // Section header label
        val headerText = TextView(requireContext()).apply {
            text = getString(R.string.leaderboard_title)
            setTextAppearance(R.style.TextAppearance_TeamPulse_LabelMedium)
            setTextColor(resources.getColor(R.color.text_muted, null))
            letterSpacing = 0.12f
            isAllCaps = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm)
            }
        }
        container.addView(headerText)

        viewLifecycleOwner.lifecycleScope.launch {
            val leaderboard: List<StudentProgress> = viewModel.getTeamLeaderboard(team.teamId)

            if (leaderboard.isEmpty() || leaderboard.all { it.totalXp == 0 }) {
                // Empty state
                val emptyText = TextView(requireContext()).apply {
                    text = getString(R.string.leaderboard_empty)
                    setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
                    setTextColor(resources.getColor(R.color.text_muted, null))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        val spacing = resources.getDimensionPixelSize(R.dimen.spacing_sm)
                        setMargins(0, spacing, 0, spacing)
                    }
                }
                container.addView(emptyText)
            } else {
                val medals = listOf("🏆", "🥈", "🥉")
                leaderboard.forEachIndexed { index, progress ->
                    val row = createLeaderboardRow(
                        medal = medals.getOrElse(index) { "  " },
                        rank = index + 1,
                        displayName = progress.displayName,
                        xp = progress.totalXp,
                        tasksCompleted = progress.tasksCompleted,
                        hasTaskMasterBadge = progress.hasTaskMasterBadge,
                        hasCollaboratorBadge = progress.hasCollaboratorBadge,
                        hasCommunicatorBadge = progress.hasCommunicatorBadge,
                        hasMvpBadge = progress.hasMvpBadge
                    )
                    container.addView(row)
                }
            }
        }
    }

    /**
     * Build a single leaderboard row:
     *   🏆  Alice Johnson    120 XP  10 tasks  [⭐ TaskMaster]
     */
    private fun createLeaderboardRow(
        medal: String,
        rank: Int,
        displayName: String,
        xp: Int,
        tasksCompleted: Int,
        hasTaskMasterBadge: Boolean,
        hasCollaboratorBadge: Boolean = false,
        hasCommunicatorBadge: Boolean = false,
        hasMvpBadge: Boolean = false
    ): View {
        val rowLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                val v = resources.getDimensionPixelSize(R.dimen.spacing_xs)
                setMargins(0, v, 0, v)
            }
        }

        // Medal / rank label
        val medalText = TextView(requireContext()).apply {
            text = medal
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_size_xl),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Name + badge chip stacked vertically
        val nameLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val nameText = TextView(requireContext()).apply {
            text = displayName
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
            setTextColor(resources.getColor(R.color.text_primary, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        nameLayout.addView(nameText)

        // Build earned badge chip string
        val earnedBadges = buildString {
            if (hasMvpBadge) append("🌟 ")
            if (hasTaskMasterBadge) append("⭐ TaskMaster  ")
            if (hasCollaboratorBadge) append("🤝 Collaborator  ")
            if (hasCommunicatorBadge) append("💬 Communicator  ")
        }.trimEnd()

        if (earnedBadges.isNotEmpty()) {
            val badgeText = TextView(requireContext()).apply {
                text = earnedBadges
                textSize = 11f
                setTextColor(resources.getColor(R.color.warning, null))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs)
                }
            }
            nameLayout.addView(badgeText)
        }

        // XP + tasks (right-aligned)
        val statsLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val xpText = TextView(requireContext()).apply {
            text = getString(R.string.leaderboard_xp_format, xp)
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
            setTextColor(resources.getColor(R.color.secondary, null))
            gravity = android.view.Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val tasksText = TextView(requireContext()).apply {
            text = resources.getQuantityString(
                R.plurals.leaderboard_tasks_format,
                tasksCompleted,
                tasksCompleted
            )
            textSize = 11f
            setTextColor(resources.getColor(R.color.text_muted, null))
            gravity = android.view.Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs)
            }
        }

        statsLayout.addView(xpText)
        statsLayout.addView(tasksText)

        rowLayout.addView(medalText)
        rowLayout.addView(nameLayout)
        rowLayout.addView(statsLayout)

        return rowLayout
    }

    private fun createMemberRow(student: com.cutm.TeamPulse.domain.model.Student, team: Team): View {
        val rowLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                val verticalSpacing = resources.getDimensionPixelSize(R.dimen.spacing_xs)
                setMargins(0, verticalSpacing, 0, verticalSpacing)
            }
        }

        val memberInfoLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val nameText = TextView(requireContext()).apply {
            text = student.displayName
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val emailText = TextView(requireContext()).apply {
            text = student.studentEmail
            setTextAppearance(R.style.TextAppearance_TeamPulse_BodyMedium)
            setTextColor(resources.getColor(R.color.text_secondary, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        memberInfoLayout.addView(nameText)
        memberInfoLayout.addView(emailText)

        // Remove icon
        val removeIcon = com.google.android.material.button.MaterialButton(
            requireContext(),
            null,
            com.google.android.material.R.attr.materialIconButtonStyle
        ).apply {
            icon = resources.getDrawable(R.drawable.ic_delete_24, null)
            iconTint = resources.getColorStateList(R.color.error, null)
            val size = (48 * resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener {
                showRemoveMemberConfirmation(team, student)
            }
        }

        rowLayout.addView(memberInfoLayout)
        rowLayout.addView(removeIcon)

        return rowLayout
    }

    private fun showRemoveMemberConfirmation(team: Team, student: com.cutm.TeamPulse.domain.model.Student) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.remove_member_confirm_title)
            .setMessage(getString(R.string.remove_member_confirm_message, student.displayName))
            .setNegativeButton(R.string.create_task_button_cancel, null)
            .setPositiveButton(R.string.remove_member_button) { _, _ ->
                removeMember(team, student)
            }
            .show()
    }

    private fun removeMember(team: Team, student: com.cutm.TeamPulse.domain.model.Student) {
        // Remove member (result will be delivered via Flow - observed in setupObservers)
        viewModel.removeMemberFromTeam(team.teamId, student.studentEmail)
    }

    private fun formatProjectStatus(status: ProjectStatus): String {
        return when (status) {
            ProjectStatus.ACTIVE -> "Active"
            ProjectStatus.ARCHIVED -> "Archived"
        }
    }

    private fun showDeleteTeamConfirmation(team: Team) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_team_confirm_title)
            .setMessage(getString(R.string.delete_team_confirm_message, team.teamName))
            .setNegativeButton(R.string.create_task_button_cancel, null)
            .setPositiveButton(R.string.delete_task_confirm_delete) { _, _ ->
                deleteTeam(team)
            }
            .show()
    }

    private fun deleteTeam(team: Team) {
        viewModel.deleteTeam(team.teamId)
        Toast.makeText(requireContext(), R.string.delete_team_success, Toast.LENGTH_SHORT).show()
    }

    private fun showDeleteProjectConfirmation(project: Project) {
        viewLifecycleOwner.lifecycleScope.launch {
            val teamCount = viewModel.getTeamCount(project.projectId)
            val taskCount = viewModel.getTaskCount(project.projectId)

            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.delete_project_confirm_title)
                .setMessage(
                    getString(
                        R.string.delete_project_confirm_message,
                        project.name,
                        teamCount,
                        taskCount
                    )
                )
                .setNegativeButton(R.string.create_task_button_cancel, null)
                .setPositiveButton(R.string.delete_task_confirm_delete) { _, _ ->
                    deleteProject(project)
                }
                .show()
        }
    }

    private fun deleteProject(project: Project) {
        viewModel.deleteProject(project.projectId)
        Toast.makeText(requireContext(), R.string.delete_project_success, Toast.LENGTH_SHORT).show()
        findNavController().navigateUp()
    }
}
