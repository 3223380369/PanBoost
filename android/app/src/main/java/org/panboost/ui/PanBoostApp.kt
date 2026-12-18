package org.panboost.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.panboost.core.ui.design.AuroraBackdrop
import org.panboost.feature.accounts.AccountsScreen
import org.panboost.feature.download.DownloadScreen
import org.panboost.feature.history.HistoryScreen
import org.panboost.feature.home.HomeScreen
import org.panboost.feature.login.LoginScreen
import org.panboost.feature.logs.LogsScreen
import org.panboost.feature.share.ShareScreen

/**
 * 根导航（v0.22：五 Tab + Material 3 Expressive ShortNavigationBar）。
 *
 * 导航条换成 Expressive 短导航栏（胶囊指示器 + 弹性空间动效），
 * 页面底色由 AuroraBackdrop 纯色铺底（v0.26 起不用渐变），Scaffold 透明化。
 */
@Composable
fun PanBoostApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    AuroraBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            // v0.37：状态栏 inset 由各页 AppTopBar 单独消费一次；外层不再叠加，
            // 否则标题上方空白被算两遍（截图里顶部一大片空白的根因）。
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (currentDestination?.hierarchy?.any { it.route in tabRoutes } == true) {
                    // v0.34：Expressive ShortNavigationBar 过高、胶囊横向撑得太宽，
                    // 换回标准 NavigationBar——高度更紧凑、5 项均分不拥挤。
                    NavigationBar(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        tonalElevation = 0.dp,
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy
                                ?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(tabRoutes.first()) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        tab.icon,
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = TAB_SHARE,
                modifier = Modifier.padding(innerPadding),
                // v0.23：Tab 切换用短淡入淡出（默认 700ms 长过渡是"切页慢半拍"的主因）
                enterTransition = { fadeIn(tween(140)) },
                exitTransition = { fadeOut(tween(90)) },
                popEnterTransition = { fadeIn(tween(140)) },
                popExitTransition = { fadeOut(tween(90)) },
            ) {
                composable(TAB_SHARE) {
                    ShareScreen(
                        onOpenDownload = { navController.navigate(TAB_DOWNLOAD) },
                    )
                }
                composable(TAB_HOME) {
                    HomeScreen(
                        onOpenDownload = { navController.navigate(TAB_DOWNLOAD) },
                        onOpenAccounts = { navController.navigate(TAB_ACCOUNTS) },
                    )
                }
                composable(TAB_DOWNLOAD) {
                    DownloadScreen()
                }
                composable(TAB_HISTORY) {
                    HistoryScreen()
                }
                composable(TAB_ACCOUNTS) {
                    AccountsScreen(
                        onLoginPan = { panKey ->
                            navController.navigate("login/$panKey")
                        },
                        onOpenLogs = { navController.navigate("logs") },
                    )
                }
                composable(
                    route = "login/{panKey}",
                    arguments = listOf(
                        navArgument("panKey") { type = NavType.StringType },
                    ),
                ) {
                    LoginScreen(
                        onLoggedIn = { navController.popBackStack() },
                    )
                }
                composable("logs") {
                    LogsScreen()
                }
            }
        }
    }
}

private const val TAB_SHARE = "share"
private const val TAB_HOME = "home"
private const val TAB_DOWNLOAD = "download"
private const val TAB_HISTORY = "history"
private const val TAB_ACCOUNTS = "accounts"

private val tabRoutes = setOf(
    TAB_SHARE, TAB_HOME, TAB_DOWNLOAD, TAB_HISTORY, TAB_ACCOUNTS,
)

private data class TabSpec(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    TabSpec(TAB_SHARE, "分享", Icons.Filled.Share),
    TabSpec(TAB_HOME, "网盘", Icons.Filled.VideoLibrary),
    TabSpec(TAB_DOWNLOAD, "下载", Icons.Filled.Download),
    TabSpec(TAB_HISTORY, "历史", Icons.Filled.History),
    TabSpec(TAB_ACCOUNTS, "账号", Icons.Filled.ManageAccounts),
)
