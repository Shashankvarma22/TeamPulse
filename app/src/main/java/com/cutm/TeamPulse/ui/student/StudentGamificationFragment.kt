package com.cutm.TeamPulse.ui.student

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cutm.TeamPulse.R
import com.cutm.TeamPulse.databinding.FragmentStudentGamificationBinding
import com.cutm.TeamPulse.domain.model.StudentProgress
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Dedicated gamification tab for students.
 *
 * Reuses [StudentHomeViewModel] (same instance shared with [StudentHomeFragment]
 * via the parent shell's scope) so no data is re-fetched.
 *
 * Displays:
 *  - Total XP / Tasks Done / Rank stats
 *  - All four achievement badges with locked/unlocked state and progress hints
 *  - Full team leaderboard with medal emojis and "(You)" highlight
 */
@AndroidEntryPoint
class StudentGamificationFragment : Fragment() {

    private var _binding: FragmentStudentGamificationBinding? = null
    private val binding get() = _binding!!

    // Scoped to this fragment — ViewModel is lightweight (only observes existing repos)
    private val viewModel: StudentHomeViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStudentGamificationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Set toolbar as ActionBar so the title shows correctly
        (requireActivity() as AppCompatActivity).setSupportActionBar(binding.toolbar)

        observeViewModel()
    }

    private fun observeViewModel() {
        // Stats card + badge list
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.myProgress.collect { progress ->
                    renderStats(progress)
                    renderAchievements(progress)
                }
            }
        }

        // Rank stat
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.myRank.collect { rank ->
                    binding.rankValue.text = if (rank != null) "#$rank" else "—"
                }
            }
        }

        // Pending XP (tasks awaiting approval)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.myTasks.collect { tasks ->
                    val pending = tasks.filter {
                        it.task.status == com.cutm.TeamPulse.domain.model.TaskStatus.PENDING_APPROVAL
                    }
                    val pendingXp = pending.sumOf { taskData ->
                        val t = taskData.task
                        if (t.xpReward > 0) t.xpReward
                        else (t.weight * 10).toInt().coerceAtLeast(10)
                    }
                    binding.pendingXpValue.text = pendingXp.toString()
                }
            }
        }

        // Full leaderboard
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    viewModel.teamLeaderboard,
                    viewModel.myProgress
                ) { board, me -> board to me?.studentEmail }
                    .collect { (board, myEmail) ->
                        renderLeaderboard(board, myEmail)
                    }
            }
        }

        // XP History
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.myXpHistory.collect { history ->
                    renderXpHistory(history)
                }
            }
        }
    }

    // ── Stats ──────────────────────────────────────────────────────────────────

    private fun renderStats(progress: StudentProgress?) {
        val totalXp = progress?.totalXp ?: 0
        val tasksCompleted = progress?.tasksCompleted ?: 0
        val level = progress?.level ?: 1

        binding.xpValue.text = totalXp.toString()
        binding.tasksValue.text = tasksCompleted.toString()
        binding.levelValue.text = "Lv $level"

        // Calculate XP bounds for current level
        val currentLevelXp = progress?.xpForCurrentLevel ?: 0
        val nextLevelXp = progress?.xpForNextLevel 
            ?: com.cutm.TeamPulse.data.local.entity.StudentProgressEntity.LEVEL_THRESHOLDS.getOrNull(level)

        if (nextLevelXp != null) {
            val band = nextLevelXp - currentLevelXp
            val progressInBand = (totalXp - currentLevelXp).coerceAtLeast(0)
            val pct = if (band > 0) (progressInBand.toFloat() / band).coerceIn(0f, 1f) else 0f
            binding.levelCircularProgress.progress = (pct * 100).toInt()
            binding.levelProgressText.text = "$progressInBand / $band XP to Lv ${level + 1}"
        } else {
            binding.levelCircularProgress.progress = 100
            binding.levelProgressText.text = "Max level reached!"
        }

        // Streak display
        val streak = progress?.currentStreak ?: 0
        binding.streakValue.text = if (streak > 0) "$streak🔥" else "—"
        binding.longestStreakText.text = "Longest: ${progress?.longestStreak ?: 0} days"
    }

    // ── Achievements ───────────────────────────────────────────────────────────

    private fun renderAchievements(progress: StudentProgress?) {
        binding.achievementsContainer.removeAllViews()

        val tasksCompleted = progress?.tasksCompleted ?: 0
        val onTimeTasks = progress?.onTimeTaskCount ?: 0
        val totalXp = progress?.totalXp ?: 0
        val streak = progress?.currentStreak ?: 0
        val contributions = progress?.contributionCount ?: 0
        val peerFeedbacks = progress?.peerFeedbackCount ?: 0

        val badges = listOf(
            BadgeProgressInfo(
                emoji = "🎯",
                name = "First Step",
                description = "Complete your first approved task",
                unlocked = progress?.hasFirstStepBadge == true,
                currentValue = minOf(tasksCompleted, 1),
                targetValue = 1,
                unit = "task"
            ),
            BadgeProgressInfo(
                emoji = "⭐",
                name = "TaskMaster",
                description = "Complete 10 approved tasks",
                unlocked = progress?.hasTaskMasterBadge == true,
                currentValue = minOf(tasksCompleted, 10),
                targetValue = 10,
                unit = "tasks"
            ),
            BadgeProgressInfo(
                emoji = "⏰",
                name = "Deadline Hero",
                description = "5 on-time task completions",
                unlocked = progress?.hasDeadlineHeroBadge == true,
                currentValue = minOf(onTimeTasks, 5),
                targetValue = 5,
                unit = "on-time tasks"
            ),
            BadgeProgressInfo(
                emoji = "💯",
                name = "Century Club",
                description = "Earn 1000 total XP",
                unlocked = progress?.hasCenturyClubBadge == true,
                currentValue = minOf(totalXp, 1000),
                targetValue = 1000,
                unit = "XP"
            ),
            BadgeProgressInfo(
                emoji = "🔥",
                name = "Consistency Star",
                description = "Maintain a 7-day streak",
                unlocked = progress?.hasConsistencyStarBadge == true,
                currentValue = minOf(streak, 7),
                targetValue = 7,
                unit = "streak days"
            ),
            BadgeProgressInfo(
                emoji = "🤝",
                name = "Collaborator",
                description = "20 team contributions",
                unlocked = progress?.hasCollaboratorBadge == true,
                currentValue = minOf(contributions, 20),
                targetValue = 20,
                unit = "contributions"
            ),
            BadgeProgressInfo(
                emoji = "💬",
                name = "Communicator",
                description = "5 peer feedback entries",
                unlocked = progress?.hasCommunicatorBadge == true,
                currentValue = minOf(peerFeedbacks, 5),
                targetValue = 5,
                unit = "peer feedbacks"
            ),
            BadgeProgressInfo(
                emoji = "🌟",
                name = "MVP",
                description = "Top 3 finish on team leaderboard",
                unlocked = progress?.hasMvpBadge == true,
                currentValue = if (progress?.hasMvpBadge == true) 1 else 0,
                targetValue = 1,
                unit = "top 3 rank"
            )
        )

        // 1. Render Current Achievement Block
        val unlockedBadges = badges.filter { it.unlocked }
        val currentBadge = unlockedBadges.lastOrNull()
        if (currentBadge != null) {
            binding.currentBadgeEmoji.text = currentBadge.emoji
            binding.currentBadgeName.text = "${currentBadge.name} (Unlocked)"
            binding.currentBadgeDesc.text = currentBadge.description
        } else {
            binding.currentBadgeEmoji.text = "🎯"
            binding.currentBadgeName.text = "None Unlocked Yet"
            binding.currentBadgeDesc.text = "Complete tasks & earn XP to unlock achievements!"
        }

        // 2. Render Next Achievement Block
        val lockedBadges = badges.filter { !it.unlocked }
        val nextBadge = lockedBadges.maxByOrNull { it.progressFraction } ?: badges.first()

        binding.nextBadgeProgressBar.setOnTouchListener { _, _ -> true }
        if (nextBadge.unlocked) {
            binding.nextBadgeEmoji.text = "🏆"
            binding.nextBadgeName.text = "All Achievements Unlocked!"
            binding.nextBadgeDesc.text = "Awesome work! You have earned all available badges."
            binding.nextBadgeProgressPct.text = "100%"
            binding.nextBadgeProgressBar.progress = 100
            val successColor = resources.getColor(R.color.success, null)
            binding.nextBadgeProgressBar.progressTintList = android.content.res.ColorStateList.valueOf(successColor)
            binding.nextBadgeProgressBar.thumbTintList = android.content.res.ColorStateList.valueOf(successColor)
        } else {
            binding.nextBadgeEmoji.text = nextBadge.emoji
            binding.nextBadgeName.text = nextBadge.name
            binding.nextBadgeDesc.text = "${nextBadge.currentValue} / ${nextBadge.targetValue} ${nextBadge.unit} — ${nextBadge.description}"
            binding.nextBadgeProgressPct.text = "${nextBadge.progressPercent}%"
            binding.nextBadgeProgressBar.progress = nextBadge.progressPercent
            val secondaryColor = resources.getColor(R.color.secondary, null)
            binding.nextBadgeProgressBar.progressTintList = android.content.res.ColorStateList.valueOf(secondaryColor)
            binding.nextBadgeProgressBar.thumbTintList = android.content.res.ColorStateList.valueOf(secondaryColor)
        }

        // 3. Render All Achievements List
        badges.forEach { badge ->
            binding.achievementsContainer.addView(createBadgeRow(badge))
        }
    }

    private fun createBadgeRow(badge: BadgeProgressInfo): View {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = resources.getDimensionPixelSize(R.dimen.spacing_md)
            }
        }

        val topRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val emojiText = TextView(requireContext()).apply {
            text = if (badge.unlocked) badge.emoji else "🔒"
            textSize = 22f
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_size_xl),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val infoLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }

        val nameText = TextView(requireContext()).apply {
            text = badge.name
            textSize = 14f
            setTextColor(
                if (badge.unlocked) resources.getColor(R.color.text_primary, null)
                else resources.getColor(R.color.text_secondary, null)
            )
            if (badge.unlocked) {
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
        }

        val descText = TextView(requireContext()).apply {
            text = badge.description
            textSize = 12f
            setTextColor(
                if (badge.unlocked) resources.getColor(R.color.warning, null)
                else resources.getColor(R.color.text_muted, null)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs)
            }
        }

        infoLayout.addView(nameText)
        infoLayout.addView(descText)

        val progressText = TextView(requireContext()).apply {
            text = if (badge.unlocked) "UNLOCKED" else "${badge.currentValue}/${badge.targetValue} (${badge.progressPercent}%)"
            textSize = 11f
            setTextColor(
                if (badge.unlocked) resources.getColor(R.color.success, null)
                else resources.getColor(R.color.text_muted, null)
            )
            gravity = android.view.Gravity.END
        }

        topRow.addView(emojiText)
        topRow.addView(infoLayout)
        topRow.addView(progressText)
        container.addView(topRow)

        val progressBar = android.widget.SeekBar(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xs)
            }
            max = 100
            progress = badge.progressPercent
            val activeColor = if (badge.unlocked) resources.getColor(R.color.success, null)
                              else resources.getColor(R.color.secondary, null)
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

    // ── Leaderboard ────────────────────────────────────────────────────────────

    private fun renderLeaderboard(leaderboard: List<StudentProgress>, myEmail: String?) {
        binding.leaderboardContainer.removeAllViews()

        if (leaderboard.isEmpty()) {
            binding.leaderboardContainer.addView(emptyTextView("No XP earned yet on this team."))
            return
        }

        val medals = listOf("🏆", "🥈", "🥉")
        leaderboard.forEachIndexed { index, progress ->
            val isMe = myEmail != null && progress.studentEmail == myEmail
            binding.leaderboardContainer.addView(
                createLeaderboardRow(
                    medal = medals.getOrElse(index) { "   " },
                    rank = index + 1,
                    displayName = progress.displayName,
                    xp = progress.totalXp,
                    tasksCompleted = progress.tasksCompleted,
                    badges = buildBadgeChips(progress),
                    isMe = isMe
                )
            )
        }
    }

    private fun buildBadgeChips(p: StudentProgress): String = buildString {
        if (p.hasMvpBadge) append("🌟 ")
        if (p.hasTaskMasterBadge) append("⭐ ")
        if (p.hasFirstStepBadge) append("🎯 ")
        if (p.hasDeadlineHeroBadge) append("⏰ ")
        if (p.hasCenturyClubBadge) append("💯 ")
        if (p.hasConsistencyStarBadge) append("🔥 ")
        if (p.hasCollaboratorBadge) append("🤝 ")
        if (p.hasCommunicatorBadge) append("💬 ")
    }.trimEnd()

    private fun createLeaderboardRow(
        medal: String,
        rank: Int,
        displayName: String,
        xp: Int,
        tasksCompleted: Int,
        badges: String,
        isMe: Boolean
    ): View {
        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                val v = resources.getDimensionPixelSize(R.dimen.spacing_xs)
                setMargins(0, v, 0, v)
            }
            val p = resources.getDimensionPixelSize(R.dimen.spacing_xs)
            setPadding(p, p, p, p)
            if (isMe) {
                setBackgroundResource(R.drawable.bg_task_count)
            }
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
            text = if (isMe) "$displayName (You)" else displayName
            textSize = 13f
            setTextColor(
                if (isMe) resources.getColor(R.color.secondary, null)
                else resources.getColor(R.color.text_primary, null)
            )
        }
        nameLayout.addView(nameView)

        if (badges.isNotEmpty()) {
            val badgeView = TextView(requireContext()).apply {
                text = badges
                textSize = 11f
                setTextColor(resources.getColor(R.color.warning, null))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.spacing_xxs) }
            }
            nameLayout.addView(badgeView)
        }

        val statsLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val xpView = TextView(requireContext()).apply {
            text = getString(R.string.leaderboard_xp_format, xp)
            textSize = 13f
            setTextColor(resources.getColor(R.color.secondary, null))
            gravity = android.view.Gravity.END
        }

        val tasksView = TextView(requireContext()).apply {
            text = resources.getQuantityString(R.plurals.leaderboard_tasks_format, tasksCompleted, tasksCompleted)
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
        return row
    }

    private fun emptyTextView(text: String) = TextView(requireContext()).apply {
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

    // ── XP History ─────────────────────────────────────────────────────────────

    private fun renderXpHistory(history: List<com.cutm.TeamPulse.data.local.entity.XpTransactionEntity>) {
        binding.xpHistoryContainer.removeAllViews()

        if (history.isEmpty()) {
            binding.xpHistoryContainer.addView(emptyTextView("No XP earned yet. Complete tasks to earn XP!"))
            return
        }

        val dateFormat = java.text.SimpleDateFormat("MMM dd, HH:mm", java.util.Locale.getDefault())

        history.take(20).forEach { tx ->
            val row = LinearLayout(requireContext()).apply {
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

            // Icon based on reward type
            val iconText = TextView(requireContext()).apply {
                text = when (tx.rewardType) {
                    com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.TASK_COMPLETION -> "✅"
                    com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.MILESTONE       -> "🏅"
                    com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.BADGE_BONUS     -> "⭐"
                    com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.RECOGNITION     -> "🌟"
                    com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.REVERSAL        -> "↩"
                    else -> "💰"
                }
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(
                    resources.getDimensionPixelSize(R.dimen.icon_size_xl),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            val infoLayout = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val reasonText = TextView(requireContext()).apply {
                text = tx.reason
                textSize = 13f
                setTextColor(resources.getColor(R.color.text_primary, null))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val dateText = TextView(requireContext()).apply {
                text = dateFormat.format(java.util.Date(tx.awardedAt))
                textSize = 11f
                setTextColor(resources.getColor(R.color.text_muted, null))
            }
            infoLayout.addView(reasonText)
            infoLayout.addView(dateText)

            val xpText = TextView(requireContext()).apply {
                val isReversal = tx.rewardType == com.cutm.TeamPulse.data.local.entity.XpTransactionEntity.REVERSAL
                text = if (isReversal) "${tx.xpAmount} XP" else "+${tx.xpAmount} XP"
                textSize = 13f
                setTextColor(
                    if (isReversal) resources.getColor(R.color.error, null)
                    else resources.getColor(R.color.success, null)
                )
                gravity = android.view.Gravity.END
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            row.addView(iconText)
            row.addView(infoLayout)
            row.addView(xpText)
            binding.xpHistoryContainer.addView(row)
        }
    }

    private data class BadgeProgressInfo(
        val emoji: String,
        val name: String,
        val description: String,
        val unlocked: Boolean,
        val currentValue: Int,
        val targetValue: Int,
        val unit: String
    ) {
        val progressFraction: Float
            get() = if (unlocked) 1f
            else if (targetValue <= 0) 0f
            else (currentValue.toFloat() / targetValue).coerceIn(0f, 1f)

        val progressPercent: Int
            get() = (progressFraction * 100).toInt()
    }
}
