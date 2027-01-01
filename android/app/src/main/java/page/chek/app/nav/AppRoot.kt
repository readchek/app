package page.chek.app.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.material3.Badge
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import page.chek.app.R
import page.chek.app.sources.newChapterCount
import page.chek.app.sources.siteUpdates
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import page.chek.app.incomingFiles
import page.chek.app.library.ImportFailureDialog
import page.chek.app.library.library
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import page.chek.app.shared.AddServerScreen
import page.chek.app.shared.SeriesScreen
import page.chek.app.shared.ServerHomeScreen
import page.chek.app.shared.ServerLibraryScreen
import page.chek.app.shared.SharedScreen
import page.chek.app.shared.SignInScreen
import page.chek.app.sources.ExtensionsScreen
import page.chek.app.sources.KeepSitesCurrent
import page.chek.app.sources.SourceScreen
import page.chek.app.sources.SourceSeriesScreen
import page.chek.app.sources.UpdatesScreen
import page.chek.app.ui.theme.ChekTheme
import kotlin.reflect.KClass

private const val QUIET_MS = 200

private data class TabItem(val tab: AppTab, @StringRes val label: Int, val route: KClass<*>, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    TabItem(AppTab.Home, R.string.tab_home, Routes.Home::class, Icons.Outlined.Home, Icons.Filled.Home),
    TabItem(AppTab.Library, R.string.tab_library, Routes.Library::class, Icons.Outlined.LibraryBooks, Icons.Filled.LibraryBooks),
    TabItem(AppTab.Shared, R.string.tab_shared, Routes.Shared::class, Icons.Outlined.Group, Icons.Filled.Group),
    TabItem(AppTab.Search, R.string.tab_search, Routes.Search::class, Icons.Outlined.Search, Icons.Filled.Search),
)

/** The tabs, and the reader over them. */
@Composable
fun AppRoot() {
    val app = LocalApp.current
    val appearance by app.appearance.state.collectAsStateWithLifecycle()
    ChekTheme(theme = appearance.theme, mode = appearance.colorMode, phoneColors = appearance.phoneColors) {
        val nav = rememberNavController()
        val router = remember(nav) { AppRouter(nav) }
        CompositionLocalProvider(LocalRouter provides router) {
            // Files opened or shared from other apps go to the library, where
            // they can be seen arriving, whatever was on screen.
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            LaunchedEffect(router, lifecycle) {
                // The tabs have to be there before one can be chosen.
                nav.currentBackStackEntryFlow.first()
                // Another app can open Chek in a window of its own, so only the
                // one on screen takes the files.
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    app.incomingFiles.collect { uris ->
                        if (uris.isNotEmpty()) {
                            app.incomingFiles.value = emptyList()
                            router.closeReader()
                            router.select(AppTab.Library)
                            app.library.importBooks(uris)
                        }
                    }
                }
            }
            KeepSitesCurrent(app.siteUpdates, app.servers)
            Box(Modifier.fillMaxSize()) {
                val entry by nav.currentBackStackEntryAsState()
                val newChapters by app.newChapterCount().collectAsStateWithLifecycle()
                val pendingSites by app.siteUpdates.pending.collectAsStateWithLifecycle()
                val siteTotal = pendingSites.values.sum()
                val accounts by app.servers.accounts.collectAsStateWithLifecycle()
                val layoutType = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
                // On a tablet's rail each shared library gets its own entry, like the iPad sidebar.
                val listsLibraries = layoutType != NavigationSuiteType.NavigationBar &&
                    layoutType != NavigationSuiteType.ShortNavigationBarCompact &&
                    layoutType != NavigationSuiteType.ShortNavigationBarMedium
                val openLibrary = if (listsLibraries && entry != null) openLibraryOf(router) else null
                NavigationSuiteScaffold(
                    layoutType = layoutType,
                    navigationSuiteItems = {
                        tabs.forEach { item ->
                            val selected = (entry?.destination?.hierarchy?.any { it.hasRoute(item.route) } == true ||
                                (entry != null && tabOf(entry!!.destination, router) == item.tab)) &&
                                // A library open from the rail is its own entry, so no tab shows as chosen beside it.
                                openLibrary == null
                            item(
                                selected = selected,
                                onClick = { router.select(item.tab) },
                                icon = { Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null) },
                                label = { Text(stringResource(item.label)) },
                                badge = when (item.tab) {
                                    AppTab.Home -> newChapters.takeIf { it > 0 }
                                    AppTab.Shared -> siteTotal.takeIf { it > 0 }
                                    else -> null
                                }?.let { count -> { Badge { Text(if (count > 99) "99+" else "$count") } } },
                            )
                        }
                        if (listsLibraries) {
                            accounts.sortedBy { it.addedAt }.forEach { account ->
                                val selected = openLibrary == account.id
                                item(
                                    selected = selected,
                                    onClick = {
                                        router.nav.navigate(Routes.Server(account.id)) {
                                            popUpTo(router.nav.graph.startDestinationId)
                                            launchSingleTop = true
                                        }
                                    },
                                    // The same marks the Shared list uses, so a library looks the same in both places.
                                    icon = {
                                        Icon(
                                            when {
                                                account.isDemo -> if (selected) Icons.Filled.AutoAwesome else Icons.Outlined.AutoAwesome
                                                else -> if (selected) Icons.Filled.AccountBalance else Icons.Outlined.AccountBalance
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                    label = { Text(account.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    },
                ) {
                  Column(Modifier.fillMaxSize()) {
                    NavHost(
                        nav,
                        modifier = Modifier.weight(1f),
                        startDestination = Routes.Home,
                        // Quiet transitions: a short fade with a slight slide, which
                        // predictive back plays as you swipe. Switching tabs only
                        // fades, since tabs sit side by side rather than on a stack.
                        enterTransition = {
                            if (targetState.destination.isTab()) fadeIn(tween(QUIET_MS))
                            else fadeIn(tween(QUIET_MS)) + slideIntoContainer(SlideDirection.Start, tween(QUIET_MS)) { it / 12 }
                        },
                        exitTransition = { fadeOut(tween(QUIET_MS)) },
                        popEnterTransition = { fadeIn(tween(QUIET_MS)) },
                        popExitTransition = {
                            if (initialState.destination.isTab()) fadeOut(tween(QUIET_MS))
                            else fadeOut(tween(QUIET_MS)) + slideOutOfContainer(SlideDirection.End, tween(QUIET_MS)) { it / 12 }
                        },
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
                    // What you're reading, one tap away from any tab but Home,
                    // whose Continue Reading shelf already leads with it. Forms
                    // go without it, so the keyboard leaves room for the fields.
                    val destination = entry?.destination
                    val hidesNowReading = destination == null ||
                        destination.hasRoute(Routes.Home::class) ||
                        destination.hasRoute(Routes.AddServer::class) ||
                        destination.hasRoute(Routes.SignIn::class)
                    if (!hidesNowReading) {
                        page.chek.app.home.NowReadingBar()
                    }
                  }
                }
                // The reader covers the tabs, like a full screen cover on iOS.
                // The last item stays drawn while it closes, so the page
                // fades away rather than vanishing before the fade.
                var lastReading by remember { mutableStateOf<page.chek.app.reader.ReadingItem?>(null) }
                router.reading?.let { lastReading = it }
                AnimatedVisibility(
                    visible = router.reading != null,
                    enter = fadeIn() + scaleIn(initialScale = 0.96f),
                    exit = fadeOut() + scaleOut(targetScale = 0.96f),
                ) {
                    lastReading?.let { item ->
                        if (router.reading != null) BackHandler { router.closeReader() }
                        ReaderScreen(item = item, onClose = { router.closeReader() })
                    }
                }
                ImportFailureDialog()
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

private fun androidx.navigation.NavDestination.isTab(): Boolean = tabs.any { hasRoute(it.route) }

/** The shared library whose screens are showing, if any. */
private fun openLibraryOf(router: AppRouter): String? {
    for (entry in router.nav.currentBackStack.value.asReversed()) {
        val d = entry.destination
        if (d.hasRoute(Routes.Server::class)) return entry.toRoute<Routes.Server>().accountId
        if (tabs.any { d.hasRoute(it.route) }) return null
    }
    return null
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
