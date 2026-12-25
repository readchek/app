package page.chek.app.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoAccounts
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.continueReading
import page.chek.app.data.api.recentlyAdded
import page.chek.app.data.servers.DemoMode
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekLargeTopBar
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadState
import page.chek.app.ui.components.LoadingState

/** A server's home, loaded in one go so the sections appear together. */
class ServerHomeModel(private val app: AppContainer, private val accountId: String) : ViewModel() {
    data class Content(
        val continueReading: List<ChekApi.PublicationSummary>,
        /** Where you are in each of [continueReading] as the server keeps it. */
        val serverProgress: Map<Long, Double>,
        val recentlyAdded: List<ChekApi.PublicationSummary>,
        val libraries: List<ChekApi.Library>,
    )

    var state by mutableStateOf<LoadState<Content>>(LoadState.Loading)
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    private var job: Job? = null
    private var loadedFor: String? = null

    /** Loads when the person signed in changed, not on every return to the screen. */
    fun loadIfNeeded(user: String?) {
        if (loadedFor == user && state !is LoadState.Failed) return
        loadedFor = user
        load()
    }

    /** Signed out: the next sign-in loads afresh. */
    fun forget() {
        loadedFor = null
    }

    fun load() {
        job?.cancel()
        if (state is LoadState.Loaded) isRefreshing = true else state = LoadState.Loading
        job = viewModelScope.launch {
            try {
                val content = app.servers.withSession(accountId) { client ->
                    coroutineScope {
                        val libraries = async { client.libraries() }
                        val recent = async { client.recentlyAdded(null).items }
                        // The demo account is shared, so what it's "reading" is
                        // other people's; your own places are on the device.
                        val reading = async { if (accountId == DemoMode.ACCOUNT_ID) emptyList() else client.continueReading() }
                        val readingItems = reading.await()
                        Content(
                            continueReading = readingItems.map { it.publication },
                            serverProgress = readingItems.mapNotNull { item ->
                                item.progress.locator?.locations?.totalProgression?.let { item.publication.id to it }
                            }.toMap(),
                            recentlyAdded = recent.await(),
                            libraries = libraries.await(),
                        )
                    }
                }
                state = LoadState.Loaded(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // What showed before stays when a refresh fails.
                if (state !is LoadState.Loaded) state = LoadState.Failed(e)
            } finally {
                isRefreshing = false
            }
        }
    }
}

/** What's on one server: where you are, what's new, and its libraries. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerHomeScreen(route: Routes.Server) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val account = accounts.firstOrNull { it.id == route.accountId }
    val signedIn = account != null && app.servers.isSignedIn(account.id)
    val model = viewModel(key = "server-home-${route.accountId}") { ServerHomeModel(app, route.accountId) }
    var editing by remember { mutableStateOf<ServerEdit?>(null) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    // Signing back in, or in as someone else, loads the home again.
    LaunchedEffect(route.accountId, signedIn, account?.userName) {
        if (signedIn) model.loadIfNeeded(account?.userName) else model.forget()
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ChekLargeTopBar(account?.name ?: "", scrollBehavior, showBack = true) {
                if (account != null) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            ServerMenuItems(account, signedIn, onEdit = { editing = it }, onDone = { menu = false })
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when {
            account == null -> EmptyState("Library Removed", "This library has been removed.", modifier = modifier)
            !signedIn -> EmptyState(
                title = "Signed Out",
                message = "Sign in to ${account.name} to keep reading.",
                icon = Icons.Outlined.NoAccounts,
                actionLabel = "Sign In",
                onAction = { router.push(Routes.SignIn(account.id)) },
                modifier = modifier,
            )
            else -> when (val state = model.state) {
                LoadState.Loading -> LoadingState(modifier)
                is LoadState.Failed -> ErrorState(state.error, onRetry = { model.load() }, modifier = modifier)
                is LoadState.Loaded -> PullToRefreshBox(
                    isRefreshing = model.isRefreshing,
                    onRefresh = { model.load() },
                    modifier = Modifier.padding(padding.withoutBottom()).fillMaxSize(),
                ) {
                    val content = state.value
                    val client = app.servers.client(account.id)
                    val open: (ChekApi.PublicationSummary) -> Unit = { pub ->
                        scope.launch { app.openServerPublication(router, account.id, pub) }
                    }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.bottomOnly(24.dp)) {
                        if (content.continueReading.isNotEmpty()) {
                            item("continue") {
                                PublicationShelf("Continue Reading", account.id, client, content.continueReading, content.serverProgress, onOpen = open)
                            }
                        }
                        if (content.recentlyAdded.isNotEmpty()) {
                            item("recent") {
                                PublicationShelf("Recently Added", account.id, client, content.recentlyAdded, onOpen = open)
                            }
                        }
                        item("collections") { SectionHeader("Collections") }
                        if (content.libraries.isEmpty()) {
                            item("no-collections") {
                                Text(
                                    "No collections are shared with you yet. Ask the library's administrator for access.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                        items(content.libraries, key = { "library-${it.id}" }) { library ->
                            ListItem(
                                modifier = Modifier.clickable { router.push(Routes.ServerLibrary(account.id, library.id, library.name)) },
                                leadingContent = { Icon(Icons.Outlined.CollectionsBookmark, null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text(library.name) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                            )
                        }
                        // The sample library can't add sites, so the section would lead nowhere.
                        if (!account.isDemo) {
                            item("sites") { SectionHeader("Sites") }
                            item("extensions") {
                                ListItem(
                                    modifier = Modifier.clickable { router.push(Routes.Extensions(account.id)) },
                                    leadingContent = { Icon(Icons.Outlined.Public, null, tint = MaterialTheme.colorScheme.primary) },
                                    headlineContent = { Text("Add Sites") },
                                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    ServerEditDialogs(editing, onDismiss = { editing = null }, onRemoved = { router.back() })
}
