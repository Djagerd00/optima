package com.optima.optimizer.ui.navigation

import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.optima.optimizer.R
import com.optima.optimizer.ui.apps.AppsScreen
import com.optima.optimizer.ui.assistant.AssistantScreen
import com.optima.optimizer.ui.boost.BoostScreen
import com.optima.optimizer.ui.cleaner.CleanerScreen
import com.optima.optimizer.ui.cleaner.FilesScreen
import com.optima.optimizer.ui.dashboard.DashboardScreen
import com.optima.optimizer.ui.game.GameModeScreen
import com.optima.optimizer.ui.history.HistoryScreen
import com.optima.optimizer.ui.performance.PerformanceScreen
import com.optima.optimizer.ui.profile.AboutScreen
import com.optima.optimizer.ui.profile.PermissionsScreen
import com.optima.optimizer.ui.profile.ProfileScreen
import com.optima.optimizer.ui.profile.SettingsScreen
import com.optima.optimizer.ui.components.optimaBackground
import com.optima.optimizer.ui.theme.OptimaColors
import com.optima.optimizer.ui.theme.OptimaIcons

object Routes {
    const val DASHBOARD = "dashboard"
    const val CLEANER = "cleaner"
    const val PERFORMANCE = "performance"
    const val APPS = "apps"
    const val PROFILE = "profile"
    const val FILES = "files"
    const val GAME = "game"
    const val ASSISTANT = "assistant"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions"
    const val ABOUT = "about"
    const val BOOST = "boost"
    const val SCAN = "scan"

    fun cleaner(tab: Int = 0, autoScan: Boolean = false) = "$CLEANER?tab=$tab&autoscan=$autoScan"
    fun performance(tab: Int = 0) = "$PERFORMANCE?tab=$tab"
    fun apps(tab: Int = 0, filter: String = "") = "$APPS?tab=$tab&filter=$filter"
    fun files(category: String? = null, folder: String? = null, title: String = "") =
        "$FILES?category=${category.orEmpty()}&folder=${Uri.encode(folder.orEmpty())}&title=${Uri.encode(title)}"
}

/** Thin wrapper so screens navigate without knowing about NavController details. */
class AppNavigator(private val nav: NavHostController) {
    /** Switches bottom tab. [restore] = false forces the given arguments (deep link into a tab). */
    fun openTab(route: String, restore: Boolean = true) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = restore }
            launchSingleTop = true
            restoreState = restore
        }
    }

    fun open(route: String) = nav.navigate(route) { launchSingleTop = true }

    fun back() {
        if (!nav.popBackStack()) openTab(Routes.DASHBOARD)
    }
}

val LocalNavigator = staticCompositionLocalOf<AppNavigator> { error("Navigator not provided") }

private data class BottomItem(val route: String, val base: String, val label: Int, val icon: ImageVector)

private val bottomItems = listOf(
    BottomItem(Routes.DASHBOARD, Routes.DASHBOARD, R.string.nav_home, OptimaIcons.Home),
    BottomItem(Routes.cleaner(), Routes.CLEANER, R.string.nav_clean, OptimaIcons.Clean),
    BottomItem(Routes.performance(), Routes.PERFORMANCE, R.string.nav_performance, OptimaIcons.Performance),
    BottomItem(Routes.apps(), Routes.APPS, R.string.nav_apps, OptimaIcons.Apps),
    BottomItem(Routes.PROFILE, Routes.PROFILE, R.string.nav_profile, OptimaIcons.Profile),
)

@Composable
fun OptimaRoot(startDestination: String?, onDestinationConsumed: () -> Unit) {
    val nav = rememberNavController()
    val navigator = remember(nav) { AppNavigator(nav) }
    val backStack by nav.currentBackStackEntryAsState()
    val currentBase = backStack?.destination?.route?.substringBefore('?')
    val showBottomBar = bottomItems.any { it.base == currentBase }

    // Deep link from a notification ("history", "game", "performance").
    LaunchedEffect(startDestination) {
        val destination = startDestination ?: return@LaunchedEffect
        when (destination) {
            Routes.PERFORMANCE -> navigator.openTab(Routes.performance(), restore = false)
            Routes.HISTORY, Routes.GAME, Routes.BOOST -> navigator.open(destination)
            Routes.SCAN -> navigator.openTab(Routes.cleaner(0, autoScan = true), restore = false)
        }
        onDestinationConsumed()
    }

    CompositionLocalProvider(LocalNavigator provides navigator) {
        Scaffold(
            modifier = Modifier.optimaBackground(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(containerColor = OptimaColors.Card, tonalElevation = 0.dp) {
                        bottomItems.forEach { item ->
                            NavigationBarItem(
                                selected = currentBase == item.base,
                                onClick = { navigator.openTab(item.route) },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = {
                                    Text(
                                        stringResource(item.label),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = OptimaColors.Accent,
                                    selectedTextColor = OptimaColors.Accent,
                                    indicatorColor = OptimaColors.Accent.copy(alpha = 0.14f),
                                    unselectedIconColor = OptimaColors.TextSecondary,
                                    unselectedTextColor = OptimaColors.TextSecondary,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Routes.DASHBOARD,
                modifier = Modifier.padding(padding),
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
            ) {
                composable(Routes.DASHBOARD) { DashboardScreen() }
                composable(
                    "${Routes.CLEANER}?tab={tab}&autoscan={autoscan}",
                    arguments = listOf(
                        navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
                        navArgument("autoscan") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { entry ->
                    CleanerScreen(
                        initialTab = entry.arguments?.getInt("tab") ?: 0,
                        autoScan = entry.arguments?.getBoolean("autoscan") ?: false,
                    )
                }
                composable(
                    "${Routes.PERFORMANCE}?tab={tab}",
                    arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                ) { entry -> PerformanceScreen(initialTab = entry.arguments?.getInt("tab") ?: 0) }
                composable(
                    "${Routes.APPS}?tab={tab}&filter={filter}",
                    arguments = listOf(
                        navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
                        navArgument("filter") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    AppsScreen(
                        initialTab = entry.arguments?.getInt("tab") ?: 0,
                        initialFilter = entry.arguments?.getString("filter").orEmpty(),
                    )
                }
                composable(Routes.PROFILE) { ProfileScreen() }
                composable(
                    "${Routes.FILES}?category={category}&folder={folder}&title={title}",
                    arguments = listOf(
                        navArgument("category") { type = NavType.StringType; defaultValue = "" },
                        navArgument("folder") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    FilesScreen(
                        category = entry.arguments?.getString("category").orEmpty(),
                        folder = entry.arguments?.getString("folder").orEmpty(),
                        title = entry.arguments?.getString("title").orEmpty(),
                    )
                }
                composable(Routes.GAME) { GameModeScreen() }
                composable(Routes.ASSISTANT) { AssistantScreen() }
                composable(Routes.HISTORY) { HistoryScreen() }
                composable(Routes.SETTINGS) { SettingsScreen() }
                composable(Routes.PERMISSIONS) { PermissionsScreen() }
                composable(Routes.ABOUT) { AboutScreen() }
                composable(Routes.BOOST) { BoostScreen() }
            }
        }
    }
}

