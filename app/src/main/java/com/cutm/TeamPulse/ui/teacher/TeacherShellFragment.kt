package com.cutm.TeamPulse.ui.teacher

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.cutm.TeamPulse.R
import com.cutm.TeamPulse.databinding.FragmentTeacherShellBinding
import dagger.hilt.android.AndroidEntryPoint

/**
 * Teacher shell fragment.
 *
 * Hosts a [BottomNavigationView] that switches between:
 *   - Home tab         → TeacherHomeFragment (+ ProjectDetail, TaskList on back-stack)
 *   - Gamification tab → TeacherGamificationFragment
 *
 * Back-press is intercepted here and forwarded to the tab NavController first.
 * Only when the tab graph has no more destinations to pop do we let the system
 * handle back (which returns to the sign-in/welcome screen via the root NavController).
 */
@AndroidEntryPoint
class TeacherShellFragment : Fragment() {

    private var _binding: FragmentTeacherShellBinding? = null
    private val binding get() = _binding!!

    private lateinit var tabNavController: NavController

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTeacherShellBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Obtain the tab-level NavController from the inner NavHostFragment
        val navHostFragment = childFragmentManager
            .findFragmentById(R.id.teacherTabNavHost) as NavHostFragment
        tabNavController = navHostFragment.navController

        // Wire BottomNavigationView to the tab NavController
        binding.teacherBottomNav.setupWithNavController(tabNavController)

        // Intercept the device back button and forward it to the tab NavController.
        // This ensures pressing Back from ProjectDetail → returns to Home,
        // and from TaskList → returns to ProjectDetail or Home (correct stack order).
        // The callback is only enabled when the tab graph has a back-stack to pop.
        val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!tabNavController.navigateUp()) {
                    // Tab graph has no more destinations to pop — disable this
                    // callback so the system handles the press (exits the shell).
                    isEnabled = false
                    requireActivity().onBackPressedDispatcher.onBackPressed()
                }
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
