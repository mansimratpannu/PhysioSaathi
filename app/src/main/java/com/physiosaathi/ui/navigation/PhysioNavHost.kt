package com.physiosaathi.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.caregiver.CaregiverScreen
import com.physiosaathi.ui.advisor.AdvisorScreen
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

/**
 * All screens and how to move between them.
 * The first screen is Onboarding until the patient has finished it, then Home.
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
    // app would flash Home and then throw them out to the sign-in screen.
    val signedIn by container.accountRepository.signedIn.collectAsStateWithLifecycle(initialValue = null)
    var hasAccount by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { hasAccount = container.accountRepository.hasAccount() }
    val accountKnown = signedIn ?: return
    val accountExists = hasAccount ?: return

    // remember: decide the start screen only once (later changes navigate explicitly).
    val startDestination = remember {
        when {
            !loaded.onboardingDone -> Routes.ONBOARDING
            // An app upgraded from before accounts existed has no account and is not locked
            // out by one: somebody mid-treatment does not lose their plan to a new feature.
            !accountExists -> Routes.HOME
            accountKnown -> Routes.HOME
            else -> Routes.LOGIN
        }
    }
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = { nav.navigateClearingBackStack(Routes.HOME) },
                onFamilyMember = { nav.navigate(Routes.CAREGIVER) },
                onDoctor = { nav.navigate(Routes.DOCTOR) },
            )
        }
        composable(Routes.LOGIN) {
            LoginScreen(
                onSignedIn = { nav.navigateClearingBackStack(Routes.HOME) },
                onDataCleared = { nav.navigateClearingBackStack(Routes.ONBOARDING) },
                onFamilyMember = { nav.navigate(Routes.CAREGIVER) },
                onDoctor = { nav.navigate(Routes.DOCTOR) },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onNavigate = { route ->
                    // The four tabs switch; everything else is an ordinary push with a way back.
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
                onOpenDoctor = { nav.navigate(Routes.DOCTOR) },
                onDataCleared = { nav.navigateClearingBackStack(Routes.ONBOARDING) },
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
                onBack = { nav.popBackStack() },
                entryRole = com.physiosaathi.sync.LinkRole.DOCTOR,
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
                onEditPlan = { nav.navigate(Routes.PLAN) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PLAN) {
            PlanScreen(
                onBack = { nav.popBackStack() },
                onTab = { route -> nav.switchTab(route) },
                onOpenAdvisor = { nav.navigate(Routes.ADVISOR) },
                onOpenExercise = { item ->
                    nav.navigate(Routes.exerciseDetail(item.exerciseId, item.side, item.repsPerSet, item.sets, item.id))
                },
            )
        }
        composable(Routes.PLAN_ADD_MEDICINE) {
            PlanScreen(
                onBack = { nav.popBackStack() },
                onTab = { route -> nav.switchTab(route) },
                onOpenAdvisor = { nav.navigate(Routes.ADVISOR) },
                onOpenExercise = { item ->
                    nav.navigate(Routes.exerciseDetail(item.exerciseId, item.side, item.repsPerSet, item.sets, item.id))
                },
                openMedicineEditor = true,
            )
        }
        composable(Routes.NOTIFICATIONS) {
            NotificationsScreen(
                onBack = { nav.popBackStack() },
                onManageMedicines = { nav.navigate(Routes.PLAN) },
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
                onSetUpPlan = { nav.navigate(Routes.PLAN) },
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
        composable(Routes.ADVISOR) {
            AdvisorScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.MEDICINES) {
            MedicinesScreen(onBack = { nav.popBackStack() }, onManage = { nav.navigate(Routes.PLAN) })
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
 * Moves between the four tabs.
 *
 * `launchSingleTop` plus popping back to the start means the back stack never fills with a
 * trail of tabs. Without it, somebody tapping Home, Plan, Home, Plan would have to press Back
 * four times to leave, which is how an app earns a reputation for being stuck.
 */
/** The four destinations the bottom bar switches between. */
private val TAB_ROUTES = setOf(Routes.HOME, Routes.EXERCISE_PICKER, Routes.HISTORY, Routes.SETTINGS)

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
