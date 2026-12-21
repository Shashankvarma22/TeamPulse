package com.cutm.TeamPulse.ui.student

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
import com.cutm.TeamPulse.databinding.FragmentStudentShellBinding
import dagger.hilt.android.AndroidEntryPoint

/**
 * Student shell fragment.
 *
 * Hosts a [BottomNavigationView] switching between:
 *   - Home tab         → StudentHomeFragment
 *   - Gamification tab → StudentGamificationFragment
 *
 * Back-press is forwarded to the tab NavController first so that pressing
 * Back from any deep screen within a tab returns to that tab's previous
 * destination rather than jumping all the way out to the sign-in screen.
 */
@AndroidEntryPoint
class StudentShellFragment : Fragment() {

    private var _binding: FragmentStudentShellBinding? = null
    private val binding get() = _binding!!

    private lateinit var tabNavController: NavController

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStudentShellBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val navHostFragment = childFragmentManager
            .findFragmentById(R.id.studentTabNavHost) as NavHostFragment
        tabNavController = navHostFragment.navController

        binding.studentBottomNav.setupWithNavController(tabNavController)

        // Forward device back press to the tab graph back-stack
        val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!tabNavController.navigateUp()) {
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
