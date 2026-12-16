package com.physiosaathi.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.physiosaathi.ui.advisor.AdvisorScreen
import com.physiosaathi.ui.history.HistoryScreen
import com.physiosaathi.ui.home.HomeScreen
import com.physiosaathi.ui.medicines.MedicinesScreen
import com.physiosaathi.ui.onboarding.OnboardingScreen
import com.physiosaathi.ui.plan.PlanScreen
import com.physiosaathi.ui.report.ReportScreen
import com.physiosaathi.ui.session.ExercisePickerScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.physiosaathi.ui.account.LoginScreen
import com.physiosaathi.ui.session.SessionScreen
import com.physiosaathi.ui.session.SessionViewModel
import com.physiosaathi.ui.settings.SettingsScreen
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
            OnboardingScreen(onFinished = { nav.navigateClearingBackStack(Routes.HOME) })
        }
        composable(Routes.LOGIN) {
            LoginScreen(onSignedIn = { nav.navigateClearingBackStack(Routes.HOME) })
        }
        composable(Routes.HOME) {
            HomeScreen(onNavigate = { route -> nav.navigate(route) })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onDataCleared = { nav.navigateClearingBackStack(Routes.ONBOARDING) },
                onSignedOut = { nav.navigateClearingBackStack(Routes.LOGIN) },
            )
        }
        composable(Routes.EXERCISE_PICKER) {
            ExercisePickerScreen(
                onBack = { nav.popBackStack() },
                onStart = { route -> nav.navigate(route) },
                onSetUpPlan = { nav.navigate(Routes.PLAN) },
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
            ),
        ) {
            SessionScreen(onClose = { nav.popBackStack() })
        }
        composable(Routes.PLAN) {
            PlanScreen(
                onBack = { nav.popBackStack() },
                onOpenAdvisor = { nav.navigate(Routes.ADVISOR) },
            )
        }
        composable(Routes.ADVISOR) {
            AdvisorScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.WALK) {
            WalkScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.HISTORY) {
            HistoryScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.MEDICINES) {
            MedicinesScreen(onBack = { nav.popBackStack() }, onManage = { nav.navigate(Routes.PLAN) })
        }
        composable(Routes.REPORT) {
            ReportScreen(onBack = { nav.popBackStack() })
        }
    }
}

/** Go to [route] and forget every earlier screen (so Back closes the app instead of returning). */
private fun NavHostController.navigateClearingBackStack(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
