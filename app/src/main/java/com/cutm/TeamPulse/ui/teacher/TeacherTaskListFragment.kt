package com.cutm.TeamPulse.ui.teacher

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.cutm.TeamPulse.R
import com.cutm.TeamPulse.databinding.FragmentTeacherTaskListBinding
import com.cutm.TeamPulse.domain.model.TaskAssignment
import com.cutm.TeamPulse.domain.model.TaskStatus
import com.cutm.TeamPulse.ui.common.BaseFragment
import com.cutm.TeamPulse.ui.common.TaskItemView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class TeacherTaskListFragment : BaseFragment<FragmentTeacherTaskListBinding>(
    FragmentTeacherTaskListBinding::inflate
) {

    private val viewModel: TeacherTaskListViewModel by viewModels()
    private val args: TeacherTaskListFragmentArgs by navArgs()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Set toolbar title to project name and wire up back navigation
        binding.toolbar.title = args.projectName
        (requireActivity() as androidx.appcompat.app.AppCompatActivity)
            .setSupportActionBar(binding.toolbar)
        binding.toolbar.setNavigationOnClickListener {
            findNavController().navigateUp()
        }

        // Hide the duplicate projectNameText since toolbar already shows it
        binding.projectNameText.visibility = View.GONE

        binding.createTaskFab.setOnClickListener {
            CreateTaskBottomSheet.newInstance()
                .show(childFragmentManager, "CreateTaskBottomSheet")
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch {
                    viewModel.tasks.collect { tasks ->
                        renderTasks(tasks)
                    }
                }

                launch {
                    viewModel.pendingApprovalTasks.collect { pending ->
                        renderPendingApprovalSection(pending)
                    }
                }

                launch {
                    viewModel.teamName.collect { name ->
                        binding.teamNameText.text = name ?: ""
                        binding.teamNameText.isVisible = name != null
                    }
                }
            }
        }
    }

    // ── Pending Approval section ────────────────────────────────────────────────

    private fun renderPendingApprovalSection(pending: List<TeacherTaskData>) {
        // The approval section is injected dynamically above the main task list.
        // We tag the container view so we can find and replace it on updates.
        val root = binding.tasksContainer.parent as? LinearLayout ?: return

        val existingSection = root.findViewWithTag<LinearLayout>("pending_approval_section")
        existingSection?.let { root.removeView(it) }

        if (pending.isEmpty()) return

        val section = LinearLayout(requireContext()).apply {
            tag = "pending_approval_section"
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_lg)
            }
        }

        // Section header
        val header = TextView(requireContext()).apply {
            text = "⏳ Pending Approval (${pending.size})"
            textSize = 13f
            setTextColor(resources.getColor(R.color.warning, null))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm)
            }
        }
        section.addView(header)

        pending.forEach { taskData ->
            section.addView(createApprovalCard(taskData))
        }

        // Insert before the main tasks container (index 0 or just before it)
        val tasksIndex = root.indexOfChild(binding.tasksContainer)
        root.addView(section, if (tasksIndex >= 0) tasksIndex else 0)
    }

    private fun createApprovalCard(taskData: TeacherTaskData): View {
        val task = taskData.task
        val xpLabel = if (task.xpReward > 0) "${task.xpReward} XP"
                      else "${(task.weight * 10).toInt()} XP (auto)"

        val card = MaterialCardView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm) }
            setCardBackgroundColor(resources.getColor(R.color.surface_elevated, null))
            strokeColor = resources.getColor(R.color.warning, null)
            strokeWidth = resources.getDimensionPixelSize(R.dimen.card_stroke_width) * 2
            cardElevation = resources.getDimension(R.dimen.card_elevation)
            radius = resources.getDimension(R.dimen.card_corner_radius)
            val p = resources.getDimensionPixelSize(R.dimen.card_padding)
            setContentPadding(p, p, p, p)
        }

        val content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Title row
        val titleRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleText = TextView(requireContext()).apply {
            text = task.title
            textSize = 14f
            setTextColor(resources.getColor(R.color.text_primary, null))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val xpBadge = TextView(requireContext()).apply {
            text = xpLabel
            textSize = 12f
            setTextColor(resources.getColor(R.color.secondary, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        titleRow.addView(titleText)
        titleRow.addView(xpBadge)

        // Assignee + due date info
        val infoText = TextView(requireContext()).apply {
            val due = when {
                taskData.daysUntilDue < 0 -> getString(R.string.overdue)
                taskData.daysUntilDue == 0 -> getString(R.string.due_today)
                else -> getString(R.string.due_in_days, taskData.daysUntilDue)
            }
            text = "${task.assigneeEmail}  ·  $due"
            textSize = 12f
            setTextColor(resources.getColor(R.color.text_muted, null))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xs) }
        }

        // Approve / Reject buttons
        val buttonsRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.spacing_md) }
        }

        val approveBtn = MaterialButton(requireContext()).apply {
            text = "✓ Approve (+$xpLabel)"
            textSize = 13f
            setBackgroundColor(resources.getColor(R.color.success, null))
            setTextColor(resources.getColor(R.color.white, null))
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginEnd = resources.getDimensionPixelSize(R.dimen.spacing_sm) }
            setOnClickListener {
                showApproveConfirmation(task, xpLabel)
            }
        }

        val rejectBtn = MaterialButton(
            requireContext(),
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "✗ Reject"
            textSize = 13f
            setTextColor(resources.getColor(R.color.error, null))
            strokeColor = android.content.res.ColorStateList.valueOf(
                resources.getColor(R.color.error, null)
            )
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
            setOnClickListener {
                showRejectConfirmation(task)
            }
        }

        buttonsRow.addView(approveBtn)
        buttonsRow.addView(rejectBtn)

        content.addView(titleRow)
        content.addView(infoText)
        content.addView(buttonsRow)
        card.addView(content)
        return card
    }

    private fun showApproveConfirmation(task: TaskAssignment, xpLabel: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Approve Task?")
            .setMessage("Mark \"${task.title}\" as Done and award $xpLabel to ${task.assigneeEmail}?")
            .setPositiveButton("Approve") { _, _ ->
                viewModel.approveTask(task.taskId)
                Toast.makeText(requireContext(), "Task approved — XP awarded!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRejectConfirmation(task: TaskAssignment) {
        // Provide a text input for rejection feedback
        val input = android.widget.EditText(requireContext()).apply {
            hint = "Reason for rejection (optional)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 3
            val p = resources.getDimensionPixelSize(R.dimen.spacing_base)
            setPadding(p, p, p, p)
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Reject Submission?")
            .setMessage("Return \"${task.title}\" to In Progress?")
            .setView(input)
            .setPositiveButton("Reject") { _, _ ->
                val feedback = input.text.toString().trim()
                viewModel.rejectTask(task.taskId, feedback)
                Toast.makeText(requireContext(), "Task returned to In Progress.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Main task list ─────────────────────────────────────────────────────────

    private fun renderTasks(tasks: List<TeacherTaskData>) {
        binding.tasksContainer.removeAllViews()

        if (tasks.isEmpty()) {
            binding.tasksContainer.isVisible = false
            binding.tasksEmptyState.isVisible = true
        } else {
            binding.tasksContainer.isVisible = true
            binding.tasksEmptyState.isVisible = false

            tasks.forEach { taskData ->
                val taskView = TaskItemView(requireContext()).apply {
                    val dueDateText = when {
                        taskData.daysUntilDue < 0 -> getString(R.string.overdue)
                        taskData.daysUntilDue == 0 -> getString(R.string.due_today)
                        else -> getString(R.string.due_in_days, taskData.daysUntilDue)
                    }
                    setTaskData(
                        title = taskData.task.title,
                        status = taskData.task.status,
                        dueDate = dueDateText
                    )
                    setOnClickListener {
                        showEditTaskBottomSheet(taskData.task)
                    }
                }

                val layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_sm) }

                binding.tasksContainer.addView(taskView, layoutParams)
            }
        }
    }

    private fun showEditTaskBottomSheet(task: TaskAssignment) {
        EditTaskBottomSheet.newInstance(
            taskId = task.taskId,
            title = task.title,
            description = task.description,
            status = task.status,
            dueDate = task.dueDate,
            weight = task.weight,
            teamId = task.teamId,
            projectId = task.projectId,
            assigneeEmail = task.assigneeEmail,
            remoteRowIndex = task.remoteRowIndex,
            xpReward = task.xpReward,
        ).show(childFragmentManager, "EditTaskBottomSheet")
    }
}
