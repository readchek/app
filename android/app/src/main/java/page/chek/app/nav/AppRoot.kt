package page.chek.app.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.material3.Badge
import page.chek.app.sources.newChapterCount
import page.chek.app.sources.siteUpdates
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import page.chek.app.home.HomeScreen
import page.chek.app.library.LibraryScreen
import page.chek.app.reader.ReaderScreen
import page.chek.app.search.SearchScreen
import page.chek.app.settings.SettingsScreen
import page.chek.app.settings.appearance
import page.chek.app.LocalApp
import page.chek.app.shared.AddServerScreen
import page.chek.app.shared.SeriesScreen
import page.chek.app.shared.ServerHomeScreen
import page.chek.app.shared.ServerLibraryScreen
import page.chek.app.shared.SharedScreen
import page.chek.app.shared.SignInScreen
import page.chek.app.sources.ExtensionsScreen
import page.chek.app.sources.SourceScreen
import page.chek.app.sources.SourceSeriesScreen
import page.chek.app.sources.UpdatesScreen
import page.chek.app.ui.theme.ChekTheme
import kotlin.reflect.KClass

private const val QUIET_MS = 200

private data class TabItem(val tab: AppTab, val label: String, val route: KClass<*>, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    TabItem(AppTab.Home, "Home", Routes.Home::class, Icons.Outlined.Home, Icons.Filled.Home),
    TabItem(AppTab.Library, "Library", Routes.Library::class, Icons.Outlined.LibraryBooks, Icons.Filled.LibraryBooks),
    TabItem(AppTab.Shared, "Shared", Routes.Shared::class, Icons.Outlined.Group, Icons.Filled.Group),
    TabItem(AppTab.Search, "Search", Routes.Search::class, Icons.Outlined.Search, Icons.Filled.Search),
)

/** The tabs, and the reader over them. */
@Composable
fun AppRoot() {
    val app = LocalApp.current
    val appearance by app.appearance.state.collectAsStateWithLifecycle()
    ChekTheme(theme = appearance.theme, mode = appearance.colorMode) {
        val nav = rememberNavController()
        val router = remember(nav) { AppRouter(nav) }
        CompositionLocalProvider(LocalRouter provides router) {
            Box(Modifier.fillMaxSize()) {
                val entry by nav.currentBackStackEntryAsState()
                val newChapters by app.newChapterCount().collectAsStateWithLifecycle()
                val pendingSites by app.siteUpdates.pending.collectAsStateWithLifecycle()
                val siteTotal = pendingSites.values.sum()
                NavigationSuiteScaffold(
                    navigationSuiteItems = {
                        tabs.forEach { item ->
                            val selected = entry?.destination?.hierarchy?.any { it.hasRoute(item.route) } == true ||
                                (entry != null && tabOf(entry!!.destination, router) == item.tab)
                            item(
                                selected = selected,
                                onClick = { router.select(item.tab) },
                                icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                                label = { Text(item.label) },
                                badge = when (item.tab) {
                                    AppTab.Home -> newChapters.takeIf { it > 0 }
                                    AppTab.Shared -> siteTotal.takeIf { it > 0 }
                                    else -> null
                                }?.let { count -> { Badge { Text(if (count > 99) "99+" else "$count") } } },
                            )
                        }
                    },
                ) {
                    NavHost(
                        nav,
                        startDestination = Routes.Home,
                        // Quiet transitions: a short fade with a slight slide,
                        // which predictive back plays as you swipe.
                        enterTransition = { fadeIn(tween(QUIET_MS)) + slideIntoContainer(SlideDirection.Start, tween(QUIET_MS)) { it / 12 } },
                        exitTransition = { fadeOut(tween(QUIET_MS)) },
                        popEnterTransition = { fadeIn(tween(QUIET_MS)) },
                        popExitTransition = { fadeOut(tween(QUIET_MS)) + slideOutOfContainer(SlideDirection.End, tween(QUIET_MS)) { it / 12 } },
                    ) {
                        composable<Routes.Home> { HomeScreen() }
                        composable<Routes.Library> { LibraryScreen() }
                        composable<Routes.Shared> { SharedScreen() }
                        composable<Routes.Search> { SearchScreen() }
                        composable<Routes.Settings> { SettingsScreen() }
                        composable<Routes.AddServer> { AddServerScreen() }
                        composable<Routes.SignIn> { SignInScreen(it.toRoute()) }
                        composable<Routes.Server> { ServerHomeScreen(it.toRoute()) }
                        composable<Routes.ServerLibrary> { ServerLibraryScreen(it.toRoute()) }
                        composable<Routes.Series> { SeriesScreen(it.toRoute()) }
                        composable<Routes.Source> { SourceScreen(it.toRoute()) }
                        composable<Routes.SourceSeries> { SourceSeriesScreen(it.toRoute()) }
                        composable<Routes.Extensions> { ExtensionsScreen(it.toRoute()) }
                        composable<Routes.Updates> { UpdatesScreen() }
                    }
                }
                // The reader covers the tabs, like a full screen cover on iOS.
                AnimatedVisibility(
                    visible = router.reading != null,
                    enter = fadeIn() + scaleIn(initialScale = 0.96f),
                    exit = fadeOut() + scaleOut(targetScale = 0.96f),
                ) {
                    router.reading?.let { item ->
                        BackHandler { router.closeReader() }
                        ReaderScreen(item = item, onClose = { router.closeReader() })
                    }
                }
                router.openingFailure?.let { (title, message) ->
                    AlertDialog(
                        onDismissRequest = { router.openingFailure = null },
                        confirmButton = { TextButton(onClick = { router.openingFailure = null }) { Text("OK") } },
                        title = { Text(title) },
                        text = message?.let { { Text(it) } },
                    )
                }
            }
        }
    }
}

/** Which tab a pushed screen belongs to: the one whose stack holds it. */
private fun tabOf(destination: androidx.navigation.NavDestination, router: AppRouter): AppTab? {
    val stack = router.nav.currentBackStack.value
    for (entry in stack.asReversed()) {
        val d = entry.destination
        tabs.forEach { if (d.hasRoute(it.route)) return it.tab }
    }
    return null
}
