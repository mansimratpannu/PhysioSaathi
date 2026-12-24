package com.physiosaathi.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.physiosaathi.PhysioApp
import com.physiosaathi.account.AccountRole
import com.physiosaathi.domain.ActivityType
import com.physiosaathi.engine.Side
import com.physiosaathi.report.ReportFiles
import com.physiosaathi.sync.LinkRole
import com.physiosaathi.ui.account.LoginDestination
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.caregiver.CaregiverScreen
import com.physiosaathi.ui.components.BottomTab
import com.physiosaathi.ui.components.LocalTabBarHeight
import com.physiosaathi.ui.components.PhysioTabBar
import com.physiosaathi.ui.components.fadeSpec
import com.physiosaathi.ui.components.moveSpec
import com.physiosaathi.ui.components.pageEnter
import com.physiosaathi.ui.components.pageExit
import com.physiosaathi.ui.components.tabEnter
import com.physiosaathi.ui.components.tabExit
import com.physiosaathi.ui.history.AwardsScreen
import com.physiosaathi.ui.history.ProgressScreen
import com.physiosaathi.ui.home.HomeScreen
import com.physiosaathi.ui.medicines.MedicinesScreen
import com.physiosaathi.ui.onboarding.OnboardingScreen
import com.physiosaathi.ui.plan.MyExercisesScreen
import com.physiosaathi.ui.plan.PlanScreen
import com.physiosaathi.ui.profile.ProfileScreen
import com.physiosaathi.ui.report.ReportScreen
import com.physiosaathi.ui.session.ExerciseDetailScreen
import com.physiosaathi.ui.session.ExercisePickerScreen
import com.physiosaathi.ui.session.SessionScreen
import com.physiosaathi.ui.session.SessionViewModel
import com.physiosaathi.ui.settings.SettingsDetailScreen
import com.physiosaathi.ui.settings.SettingsScreen
import com.physiosaathi.ui.settings.SettingsSection
import com.physiosaathi.ui.theme.LocalAnimationsOn
import com.physiosaathi.ui.walk.WalkScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * All screens and how to move between them.
 *
 * Nobody gets past the login page without an account. Who is signed in decides the first
 * screen: a doctor's patients, or a patient's Home (or setup, if they never finished it).
 *
 * The bottom bar is drawn here, once, over whichever tab is showing. Each tab used to draw its
 * own, so the bar faded out and back in with every tap on it.
 */
@Composable
fun PhysioNavHost(
    /** The first screen is known, so the launch screen can go. */
    onReady: () -> Unit = {},
) {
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
    LaunchedEffect(Unit) { onReady() }
    val nav = rememberNavController()
    val here by nav.currentBackStackEntryAsState()
    val tab = BottomTab.entries.firstOrNull { it.route == here?.destination?.route }
    var barHeight by remember { mutableStateOf(0.dp) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalTabBarHeight provides barHeight) {
            Screens(nav, startDestination, onDoctorSignedOut = {
                scope.launch {
                    container.accountRepository.signOut()
                    // The last report made here is about one of their patients.
                    withContext(Dispatchers.IO) { ReportFiles.deleteAll(container.appContext) }
                    nav.navigateClearingBackStack(Routes.LOGIN)
                }
            })
        }
        TabBarOverlay(
            tab,
            Modifier.align(Alignment.BottomCenter),
            onHeight = { barHeight = it },
            onNavigate = { nav.switchTab(it) },
        )
    }
}

/** The bottom bar, sliding out of the way on a page that is not one of the tabs. */
@Composable
private fun TabBarOverlay(tab: BottomTab?, modifier: Modifier, onHeight: (Dp) -> Unit, onNavigate: (String) -> Unit) {
    // Kept while the bar slides away, so that it leaves with the tab it had.
    var last by remember { mutableStateOf(BottomTab.HOME) }
    LaunchedEffect(tab) { if (tab != null) last = tab }
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = tab != null,
        modifier = modifier,
        enter = slideInVertically(moveSpec()) { it } + fadeIn(fadeSpec()),
        exit = slideOutVertically(moveSpec()) { it } + fadeOut(fadeSpec()),
    ) {
        PhysioTabBar(
            tab ?: last,
            Modifier.onSizeChanged { onHeight(with(density) { it.height.toDp() }) },
            onNavigate = onNavigate,
        )
    }
}

private typealias Entries = AnimatedContentTransitionScope<NavBackStackEntry>

private fun Entries.betweenTabs() =
    initialState.destination.route in TAB_ROUTES && targetState.destination.route in TAB_ROUTES

@Composable
private fun Screens(nav: NavHostController, startDestination: String, onDoctorSignedOut: () -> Unit) {
    val animated = LocalAnimationsOn.current
    fun enter(forward: Boolean): Entries.() -> EnterTransition = {
        if (!animated) EnterTransition.None else if (betweenTabs()) tabEnter else pageEnter(forward)
    }
    fun exit(forward: Boolean): Entries.() -> ExitTransition = {
        if (!animated) ExitTransition.None else if (betweenTabs()) tabExit else pageExit(forward)
    }

    NavHost(
        navController = nav,
        startDestination = startDestination,
        enterTransition = enter(forward = true),
        exitTransition = exit(forward = true),
        popEnterTransition = enter(forward = false),
        popExitTransition = exit(forward = false),
    ) {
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
                onSignedOut = onDoctorSignedOut,
                onOpenReport = { email -> nav.navigate(Routes.patientReport(email)) },
            )
        }
        composable(
            Routes.PATIENT_REPORT,
            arguments = listOf(navArgument(Routes.ARG_EMAIL) { type = NavType.StringType }),
        ) { entry ->
            ReportScreen(
                onBack = { nav.popBackStack() },
                patientEmail = entry.arguments?.getString(Routes.ARG_EMAIL).orEmpty(),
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
                onOpenExercises = { nav.navigate(Routes.MY_EXERCISES) },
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
                navArgument(Routes.ARG_HOLD) { type = NavType.IntType; defaultValue = 0 },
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
                navArgument(Routes.ARG_HOLD) { type = NavType.IntType; defaultValue = 0 },
            ),
        ) { entry ->
            val args = entry.arguments
            val exerciseId = args?.getString(Routes.ARG_EXERCISE).orEmpty()
            val side = runCatching { Side.valueOf(args?.getString(Routes.ARG_SIDE) ?: "EITHER") }
                .getOrDefault(Side.EITHER)
            val reps = args?.getInt(Routes.ARG_REPS) ?: SessionViewModel.DEFAULT_REPS
            val sets = args?.getInt(Routes.ARG_SETS) ?: 1
            val planItemId = args?.getLong(Routes.ARG_PLAN_ITEM) ?: 0L
            val holdSeconds = args?.getInt(Routes.ARG_HOLD)?.takeIf { it > 0 }
            ExerciseDetailScreen(
                exerciseId = exerciseId,
                side = side,
                repsPerSet = reps,
                sets = sets,
                holdSeconds = holdSeconds,
                onStart = {
                    nav.navigate(Routes.session(exerciseId, side, reps, sets, planItemId, holdSeconds))
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PLAN) {
            PlanScreen(onOpenExercise = { nav.navigate(Routes.exerciseDetail(it)) })
        }
        composable(Routes.MY_EXERCISES) {
            MyExercisesScreen(
                onBack = { nav.popBackStack() },
                onOpenExercise = { nav.navigate(Routes.exerciseDetail(it)) },
            )
        }
        composable(Routes.AWARDS) {
            AwardsScreen(onBack = { nav.popBackStack() })
        }
        composable(
            Routes.WALK_ACTIVITY,
            arguments = listOf(navArgument(Routes.ARG_ACTIVITY) { type = NavType.StringType }),
        ) { entry ->
            // An activity this build no longer has opens the walk rather than crashing, the
            // same courtesy the database gets.
            val name = entry.arguments?.getString(Routes.ARG_ACTIVITY)
            WalkScreen(
                activity = ActivityType.entries.firstOrNull { it.name == name } ?: ActivityType.DEFAULT,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.MEDICINES) {
            MedicinesScreen(onBack = { nav.popBackStack() }, onOpenPlan = { nav.switchTab(Routes.PLAN) })
        }
        composable(Routes.HISTORY) {
            ProgressScreen()
        }
        composable(Routes.REPORT) {
            ReportScreen(onBack = { nav.popBackStack() })
        }
    }
}

/** The destinations the bottom bar switches between. */
private val TAB_ROUTES = BottomTab.entries.map { it.route }.toSet()

/**
 * Moves between the tabs.
 *
 * `launchSingleTop` plus popping back to the start means the back stack never fills with a
 * trail of tabs. Without it, somebody tapping Home, Plan, Home, Plan would have to press Back
 * four times to leave, which is how an app earns a reputation for being stuck.
 */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { inclusive = false; saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Go to [route] and forget every earlier screen (so Back closes the app instead of returning). */
private fun NavHostController.navigateClearingBackStack(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
