package com.physiosaathi.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.physiosaathi.PhysioApp
import com.physiosaathi.account.AccountRole
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.ui.account.LoginDestination
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.caregiver.CaregiverScreen
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.history.AwardsScreen
import com.physiosaathi.ui.history.ProgressScreen
import com.physiosaathi.ui.home.HomeScreen
import com.physiosaathi.ui.home.NotificationsScreen
import com.physiosaathi.ui.medicines.MedicinesScreen
import com.physiosaathi.ui.onboarding.OnboardingScreen
import com.physiosaathi.ui.plan.PlanScreen
import com.physiosaathi.ui.profile.ProfileScreen
import com.physiosaathi.ui.report.ReportScreen
import com.physiosaathi.ui.session.ExerciseListScreen
import com.physiosaathi.ui.session.ExercisePickerScreen
import com.physiosaathi.ui.session.SessionScreen
import com.physiosaathi.ui.session.ExerciseDetailScreen
import com.physiosaathi.engine.Side
import com.physiosaathi.ui.session.SessionViewModel
import com.physiosaathi.ui.settings.SettingsDetailScreen
import com.physiosaathi.ui.settings.SettingsScreen
import com.physiosaathi.ui.settings.SettingsSection
import com.physiosaathi.ui.walk.WalkScreen
import kotlinx.coroutines.launch

/**
 * All screens and how to move between them.
 *
 * Nobody gets past the login page without an account. Who is signed in decides the first
 * screen: a doctor's patients, or a patient's Home (or setup, if they never finished it).
 */
@Composable
fun PhysioNavHost() {
    val container = (LocalContext.current.applicationContext as PhysioApp).container
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)

    // Wait until settings are loaded so we know which screen to show first.
    val loaded = settings ?: run {
        Box(Modifier.fillMaxSize())
        return
    }
    // Whether somebody is signed in has to be known before the first screen is chosen, or the
    // app would flash Home and then throw them out to the login page.
    val scope = rememberCoroutineScope()
    var startRoute by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val accounts = container.accountRepository
        startRoute = when (accounts.session()) {
            AccountRole.DOCTOR -> Routes.DOCTOR
            AccountRole.PATIENT -> if (loaded.onboardingDone) Routes.HOME else Routes.ONBOARDING
            // A first launch starts with the language, and the login page is the next step.
            // Everybody else has been here before and goes straight to logging in.
            else -> if (loaded.onboardingDone || accounts.hasAccount()) Routes.LOGIN else Routes.ONBOARDING
        }
    }
    // Decided once: later changes navigate explicitly.
    val startDestination = startRoute ?: return
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = { nav.navigateClearingBackStack(Routes.HOME) },
                onFamilyMember = { nav.navigate(Routes.CAREGIVER) },
                onDoctor = { nav.navigateClearingBackStack(Routes.DOCTOR) },
            )
        }
        composable(Routes.LOGIN) {
            LoginScreen(
                onSignedIn = { destination ->
                    nav.navigateClearingBackStack(
                        when (destination) {
                            LoginDestination.HOME -> Routes.HOME
                            LoginDestination.SETUP -> Routes.ONBOARDING
                            LoginDestination.DOCTOR -> Routes.DOCTOR
                        },
                    )
                },
                onFamilyMember = { nav.navigate(Routes.CAREGIVER) },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onNavigate = { route ->
                    // The tabs switch; everything else is an ordinary push with a way back.
                    if (route in TAB_ROUTES) nav.switchTab(route) else nav.navigate(route)
                },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onTab = { route -> nav.switchTab(route) },
                onOpen = { section -> nav.navigate(Routes.settingsSection(section.name)) },
                onOpenCaregiver = { nav.navigate(Routes.CAREGIVER) },
                onOpenReport = { nav.navigate(Routes.REPORT) },
                onDataCleared = { nav.navigateClearingBackStack(Routes.ONBOARDING) },
                onSignedOut = { nav.navigateClearingBackStack(Routes.LOGIN) },
            )
        }
        composable(
            Routes.SETTINGS_SECTION,
            arguments = listOf(navArgument(Routes.ARG_SECTION) { type = NavType.StringType }),
        ) { entry ->
            // An unknown name sends them back rather than crashing: the only way to get one is
            // a stale link into a build that has moved on.
            val name = entry.arguments?.getString(Routes.ARG_SECTION)
            val section = SettingsSection.entries.firstOrNull { it.name == name }
            if (section == null) nav.popBackStack()
            else SettingsDetailScreen(
                section = section,
                onBack = { nav.popBackStack() },
                onSignedOut = { nav.navigateClearingBackStack(Routes.LOGIN) },
                onOpenBackup = {
                    nav.navigate(Routes.settingsSection(SettingsSection.BACKUP.name))
                },
            )
        }
        composable(Routes.CAREGIVER) {
            CaregiverScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.DOCTOR) {
            CaregiverScreen(
                onBack = null,
                entryRole = LinkRole.DOCTOR,
                onSignedOut = {
                    scope.launch {
                        container.accountRepository.signOut()
                        nav.navigateClearingBackStack(Routes.LOGIN)
                    }
                },
            )
        }
        composable(Routes.PROFILE) {
            ProfileScreen(
                onBack = { nav.popBackStack() },
                onOpenAwards = { nav.navigate(Routes.AWARDS) },
            )
        }
        composable(Routes.EXERCISE_PICKER) {
            ExercisePickerScreen(
                onBack = { nav.popBackStack() },
                onTab = { route -> nav.switchTab(route) },
                onOpenExercises = { nav.navigate(Routes.EXERCISE_LIST) },
                onPickActivity = { type -> nav.navigate(Routes.walkWith(type.name)) },
            )
        }
        composable(
            route = Routes.SESSION,
            arguments = listOf(
                navArgument(Routes.ARG_EXERCISE) { type = NavType.StringType },
                navArgument(Routes.ARG_SIDE) { type = NavType.StringType; defaultValue = "EITHER" },
                navArgument(Routes.ARG_REPS) { type = NavType.IntType; defaultValue = SessionViewModel.DEFAULT_REPS },
                navArgument(Routes.ARG_SETS) { type = NavType.IntType; defaultValue = 1 },
                navArgument(Routes.ARG_PLAN_ITEM) { type = NavType.LongType; defaultValue = 0L },
                navArgument(Routes.ARG_MODE) { type = NavType.StringType; defaultValue = "CAMERA" },
            ),
        ) {
            SessionScreen(onClose = { nav.popBackStack() })
        }
        composable(
            route = Routes.EXERCISE_DETAIL,
            arguments = listOf(
                navArgument(Routes.ARG_EXERCISE) { type = NavType.StringType },
                navArgument(Routes.ARG_SIDE) { type = NavType.StringType; defaultValue = "EITHER" },
                navArgument(Routes.ARG_REPS) { type = NavType.IntType; defaultValue = SessionViewModel.DEFAULT_REPS },
                navArgument(Routes.ARG_SETS) { type = NavType.IntType; defaultValue = 1 },
                navArgument(Routes.ARG_PLAN_ITEM) { type = NavType.LongType; defaultValue = 0L },
            ),
        ) { entry ->
            val args = entry.arguments
            val exerciseId = args?.getString(Routes.ARG_EXERCISE).orEmpty()
            val side = runCatching { Side.valueOf(args?.getString(Routes.ARG_SIDE) ?: "EITHER") }
                .getOrDefault(Side.EITHER)
            val reps = args?.getInt(Routes.ARG_REPS) ?: SessionViewModel.DEFAULT_REPS
            val sets = args?.getInt(Routes.ARG_SETS) ?: 1
            val planItemId = args?.getLong(Routes.ARG_PLAN_ITEM) ?: 0L
            ExerciseDetailScreen(
                exerciseId = exerciseId,
                side = side,
                repsPerSet = reps,
                sets = sets,
                onStart = { mode -> nav.navigate(Routes.session(exerciseId, side, reps, sets, planItemId, mode)) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PLAN) {
            PlanScreen(
                onTab = { route -> nav.switchTab(route) },
                onOpenExercise = { item ->
                    nav.navigate(Routes.exerciseDetail(item.exerciseId, item.side, item.repsPerSet, item.sets, item.id))
                },
            )
        }
        composable(Routes.NOTIFICATIONS) {
            NotificationsScreen(
                onBack = { nav.popBackStack() },
                onOpenPlan = { nav.switchTab(Routes.PLAN) },
            )
        }
        composable(Routes.DAY_DETAIL) { entry ->
            val day = entry.arguments?.getString(Routes.ARG_DAY)?.toLongOrNull() ?: 0L
            com.physiosaathi.ui.history.DayDetailScreen(day = day, onBack = { nav.popBackStack() })
        }
        composable(Routes.AWARDS) {
            AwardsScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.EXERCISE_LIST) {
            ExerciseListScreen(
                onBack = { nav.popBackStack() },
                onStart = { route -> nav.navigate(route) },
                onOpenPlan = { nav.switchTab(Routes.PLAN) },
            )
        }
        composable(
            Routes.WALK_ACTIVITY,
            arguments = listOf(navArgument(Routes.ARG_ACTIVITY) { type = NavType.StringType }),
        ) { entry ->
            // An activity this build no longer has sends them to the recorder with its own
            // default rather than crashing, the same courtesy the database gets.
            val name = entry.arguments?.getString(Routes.ARG_ACTIVITY)
            WalkScreen(
                onBack = { nav.popBackStack() },
                startWith = ActivityType.entries.firstOrNull { it.name == name },
            )
        }
        composable(Routes.MEDICINES) {
            MedicinesScreen(onBack = { nav.popBackStack() }, onOpenPlan = { nav.switchTab(Routes.PLAN) })
        }
        composable(Routes.HISTORY) {
            ProgressScreen(onTab = { route -> nav.switchTab(route) }, onOpenDay = { nav.navigate(Routes.dayDetail(it)) })
        }
        composable(Routes.REPORT) {
            ReportScreen(onBack = { nav.popBackStack() })
        }
    }
}

/** Go to [route] and forget every earlier screen (so Back closes the app instead of returning). */
/**
 * Moves between the tabs.
 *
 * `launchSingleTop` plus popping back to the start means the back stack never fills with a
 * trail of tabs. Without it, somebody tapping Home, Plan, Home, Plan would have to press Back
 * four times to leave, which is how an app earns a reputation for being stuck.
 */
/** The destinations the bottom bar switches between. */
private val TAB_ROUTES = BottomTab.entries.map { it.route }.toSet()

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { inclusive = false; saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun NavHostController.navigateClearingBackStack(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
