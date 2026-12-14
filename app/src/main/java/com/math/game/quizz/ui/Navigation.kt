package com.math.game.quizz.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.math.game.quizz.data.Settings
import com.math.game.quizz.ui.screens.BotDuelScreen
import com.math.game.quizz.ui.screens.DailyScreen
import com.math.game.quizz.ui.screens.FriendsScreen
import com.math.game.quizz.ui.screens.GridScreen
import com.math.game.quizz.ui.screens.HomeScreen
import com.math.game.quizz.ui.screens.LeaderboardScreen
import com.math.game.quizz.ui.screens.LeagueScreen
import com.math.game.quizz.ui.screens.OnboardingScreen
import com.math.game.quizz.ui.screens.OnlineDuelScreen
import com.math.game.quizz.ui.screens.PracticeSetupScreen
import com.math.game.quizz.ui.screens.ProfileScreen
import com.math.game.quizz.ui.screens.RecallScreen
import com.math.game.quizz.ui.screens.SettingsScreen
import com.math.game.quizz.ui.screens.SprintScreen
import com.math.game.quizz.ui.screens.StatsScreen
import kotlinx.serialization.Serializable

object Routes {
    @Serializable data object Home
    @Serializable data object Onboarding
    /** [ops] is a comma-separated list of Operation names; empty means all four. */
    @Serializable data class Sprint(val level: Int, val practice: Boolean = false, val ops: String = "")
    @Serializable data object PracticeSetup
    @Serializable data class Grid(val difficulty: String)
    @Serializable data class Recall(val level: Int)
    @Serializable data object Daily
    @Serializable data object BotDuel
    /** [mode]: "ranked", "host" (create a room) or "join" (enter [code]). */
    @Serializable data class OnlineDuel(val mode: String, val code: String = "")
    @Serializable data object Stats
    @Serializable data object Profile
    @Serializable data object Leaderboard
    @Serializable data object League
    @Serializable data object Friends
    @Serializable data object Settings
}

@Composable
fun AppNavHost(
    navController: NavHostController = rememberNavController(),
    deepLinkRoom: String? = null,
) {
    val container = appContainer()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null as Settings?)
    val s = settings ?: return // wait for stored settings before choosing the first screen
    val back: () -> Unit = { navController.popBackStack() }

    LaunchedEffect(deepLinkRoom) {
        if (!deepLinkRoom.isNullOrBlank() && s.onboarded) navController.navigate(Routes.OnlineDuel("join", deepLinkRoom))
    }

    NavHost(navController, startDestination = if (s.onboarded) Routes.Home else Routes.Onboarding) {
        composable<Routes.Onboarding> {
            OnboardingScreen(onDone = {
                navController.navigate(Routes.Home) { popUpTo(Routes.Onboarding) { inclusive = true } }
            })
        }
        composable<Routes.Home> { HomeScreen(onNavigate = { navController.navigate(it) }) }
        composable<Routes.Sprint> { entry ->
            val r = entry.toRoute<Routes.Sprint>()
            SprintScreen(level = r.level, practice = r.practice, ops = r.ops, onBack = back)
        }
        composable<Routes.PracticeSetup> {
            PracticeSetupScreen(onStart = { level, ops -> navController.navigate(Routes.Sprint(level, practice = true, ops = ops)) }, onBack = back)
        }
        composable<Routes.Grid> { entry -> GridScreen(entry.toRoute<Routes.Grid>().difficulty, onBack = back) }
        composable<Routes.Recall> { entry -> RecallScreen(entry.toRoute<Routes.Recall>().level, onBack = back) }
        composable<Routes.Daily> { DailyScreen(onBack = back) }
        composable<Routes.BotDuel> { BotDuelScreen(onBack = back) }
        composable<Routes.OnlineDuel> { entry ->
            val r = entry.toRoute<Routes.OnlineDuel>()
            OnlineDuelScreen(mode = r.mode, code = r.code, onBack = back, onNeedProfile = {
                navController.navigate(Routes.Profile) { popUpTo(Routes.Home) }
            })
        }
        composable<Routes.Stats> { StatsScreen(onBack = back) }
        composable<Routes.Profile> { ProfileScreen(onBack = back) }
        composable<Routes.Leaderboard> { LeaderboardScreen(onBack = back, onNeedProfile = { navController.navigate(Routes.Profile) }) }
        composable<Routes.League> { LeagueScreen(onBack = back, onNeedProfile = { navController.navigate(Routes.Profile) }) }
        composable<Routes.Friends> {
            FriendsScreen(
                onBack = back,
                onNeedProfile = { navController.navigate(Routes.Profile) },
                onJoinRoom = { code -> navController.navigate(Routes.OnlineDuel("join", code)) },
                onHostRoom = { code -> navController.navigate(Routes.OnlineDuel("join", code)) },
            )
        }
        composable<Routes.Settings> { SettingsScreen(onBack = back) }
    }
}
