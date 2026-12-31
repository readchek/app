package page.chek.app.shared

import page.chek.app.data.api.ChekError
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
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
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.continueReading
import page.chek.app.data.api.recentlyAdded
import page.chek.app.data.servers.DemoMode
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import androidx.lifecycle.compose.LifecycleResumeEffect
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekLargeTopBar
import androidx.compose.foundation.layout.widthIn
import page.chek.app.library.Metrics
import androidx.compose.foundation.layout.Arrangement
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadState
import page.chek.app.ui.components.LoadingState

/** A server's home, loaded in one go so the sections appear together. */
class ServerHomeModel(private val app: AppContainer, private val accountId: String) : ViewModel() {
    @Serializable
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
    /** Why what's shown is the last answer rather than a fresh one. */
    var staleError by mutableStateOf<Throwable?>(null)
        private set
    private var job: Job? = null
    private var loadedFor: String? = null
    private val snapshot = Snapshot(app.context, "servers/$accountId/home.json", Content.serializer())

    /** Loads when the person signed in changed, not on every return to the screen. */
    fun loadIfNeeded(user: String?) {
        if (loadedFor == user && state !is LoadState.Failed) return
        val changed = loadedFor != null && loadedFor != user
        loadedFor = user
        if (changed) state = LoadState.Loading
        // Someone else signed in: the last person's answers aren't theirs to see.
        load(useSnapshot = !changed)
    }

    /** Signed out: the next sign-in loads afresh. */
    fun forget() {
        loadedFor = null
    }

    fun load(useSnapshot: Boolean = true) {
        job?.cancel()
        if (state is LoadState.Loaded) isRefreshing = true else state = LoadState.Loading
        job = viewModelScope.launch {
            // The last answer shows at once, while the server is asked again.
            if (useSnapshot && state !is LoadState.Loaded) snapshot.read()?.let { state = LoadState.Loaded(it); isRefreshing = true }
            try {
                val content = app.servers.withSession(accountId) { client ->
                    coroutineScope {
                        val libraries = async { client.libraries() }
                        val recent = async { client.recentlyAdded(null).items }
                        // The demo account is shared, so what it's "reading" is
                        // other people's; your own places are on the device.
                        val reading = async { if (accountId == DemoMode.ACCOUNT_ID) emptyList() else client.continueReading() }
                        val readingItems = reading.await()
                        app.serverProgress.note(accountId, readingItems)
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
                staleError = null
                snapshot.write(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // What showed before stays when a refresh fails, so its
                // collections and downloads stay reachable offline.
                if (state !is LoadState.Loaded) state = LoadState.Failed(e) else staleError = e
            } finally {
                isRefreshing = false
            }
        }
    }
}

/** What's on one server: where you are, what's new, and its libraries. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val uri = LocalUriHandler.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val downloadStates by app.downloads.states.collectAsStateWithLifecycle()
    // Re-read whenever a download finishes or is removed.
    val kept by produceState(emptyList<ChekApi.PublicationSummary>(), route.accountId, downloadStates) {
        value = app.downloads.kept(route.accountId)
    }
    val open: (ChekApi.PublicationSummary) -> Unit = { pub ->
        scope.launch { app.openServerPublication(router, route.accountId, pub) }
    }

    // Signing back in, or in as someone else, loads the home again.
    LaunchedEffect(route.accountId, signedIn, account?.userName) {
        if (signedIn) model.loadIfNeeded(account?.userName) else model.forget()
    }

    // On Android 17 a library at home can't be reached until you allow it,
    // and one added before then has never asked.
    val localNetwork = rememberLocalNetworkAccess()
    val unreachable = (model.state as? LoadState.Failed)?.error ?: model.staleError
    var networkRefused by remember { mutableStateOf(false) }
    LaunchedEffect(unreachable) {
        val host = account?.baseUrl?.toHttpUrlOrNull()?.host
        val missing = unreachable is ChekError.Offline && host != null && localNetwork.isMissing(host)
        // Asked once; after a no, the screen says where to change it.
        if (missing && !networkRefused && localNetwork.ask()) model.load() else networkRefused = missing
    }

    // Back from Android's settings, where it may have been allowed.
    LifecycleResumeEffect(networkRefused) {
        if (networkRefused && localNetwork.isGranted) model.load()
        onPauseOrDispose {}
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            // One library's own screen: its title already says which library this is.
            ChekLargeTopBar(account?.name ?: "", scrollBehavior, showBack = true, showsSampleLabel = false) {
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
            !signedIn -> {
                val signedOut = @Composable { m: Modifier ->
                    EmptyState(
                        title = "Signed Out",
                        message = "Sign in to ${account.name} to keep reading.",
                        icon = Icons.Outlined.NoAccounts,
                        actionLabel = "Sign In",
                        onAction = { router.push(Routes.SignIn(account.id)) },
                        modifier = m,
                    )
                }
                if (kept.isEmpty()) signedOut(modifier)
                else Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    // What's on the device needs no session.
                    signedOut(Modifier.fillMaxWidth().height(360.dp))
                    PublicationShelf("Downloaded", account.id, null, kept, style = ShelfStyle.Shelf, onOpen = open)
                }
            }
            else -> when (val state = model.state) {
                // Shelves where the library's will be, as on iOS, so nothing jumps when they arrive.
                LoadState.Loading -> Column(
                    modifier.fillMaxSize().padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(Metrics.sectionSpacing),
                ) {
                    PlaceholderShelf(featured = true)
                    PlaceholderShelf()
                }
                is LoadState.Failed -> if (networkRefused) LocalNetworkRefused(localNetwork::openSettings, modifier) else ErrorState(state.error, onRetry = { model.load() }, modifier = modifier)
                is LoadState.Loaded -> ExpressiveRefreshBox(
                    isRefreshing = model.isRefreshing,
                    onRefresh = { model.load() },
                    modifier = Modifier.padding(padding.withoutBottom()).fillMaxSize(),
                ) {
                    val content = state.value
                    val client = app.servers.client(account.id)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.bottomOnly(24.dp)) {
                        model.staleError?.let { error ->
                            item("stale") {
                                if (networkRefused) LocalNetworkRefused(localNetwork::openSettings, Modifier.animateItem().fillMaxWidth().height(240.dp))
                                else StaleNotice(error, Modifier.animateItem())
                            }
                        }
                        if (content.continueReading.isNotEmpty()) {
                            item("continue") {
                                PublicationShelf("Continue Reading", account.id, client, content.continueReading, content.serverProgress, style = ShelfStyle.Featured, onOpen = open)
                            }
                        }
                        if (content.recentlyAdded.isNotEmpty()) {
                            item("recent") {
                                PublicationShelf("Recently Added", account.id, client, content.recentlyAdded, style = ShelfStyle.Shelf, onOpen = open)
                            }
                        }
                        if (kept.isNotEmpty()) {
                            // Kept on the device, there to open whether or not the server answers.
                            item("downloaded") {
                                PublicationShelf("Downloaded", account.id, client, kept, content.serverProgress, style = ShelfStyle.Shelf, onOpen = open)
                            }
                        }
                        // Headed like the shelves above it, as iOS heads Collections and Sites, so the screen reads as one.
                        item("collections") { ShelfHeader("Collections", Modifier.startAlignedReadableWidth().padding(top = 20.dp, bottom = 8.dp)) }
                        if (content.libraries.isEmpty()) {
                            item("no-collections") {
                                Column(Modifier.startAlignedReadableWidth()) {
                                    Text(
                                        // Whoever runs the library is the one to add some, so telling
                                        // them to ask themselves would be a dead end.
                                        if (account.isAdmin) "This library is empty. Add a folder of books on its web page, and they appear here."
                                        else "No collections are shared with you yet. Ask the library's administrator for access.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                    if (account.isAdmin) {
                                        TextButton(
                                            onClick = { runCatching { uri.openUri(account.baseUrl.trimEnd('/') + "/admin") } },
                                            shapes = ButtonDefaults.shapes(),
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        ) { Text("Open Web Page") }
                                    }
                                }
                            }
                        }
                        itemsIndexed(content.libraries, key = { _, it -> "library-${it.id}" }) { index, library ->
                            GroupedItem(index, content.libraries.size, Modifier.startAlignedReadableWidth()) {
                                ListItem(
                                    modifier = Modifier.clickable { router.push(Routes.ServerLibrary(account.id, library.id, library.name)) },
                                    leadingContent = { Icon(Icons.Outlined.CollectionsBookmark, null, tint = MaterialTheme.colorScheme.primary) },
                                    headlineContent = { Text(library.name) },
                                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) },
                                    colors = groupedListItemColors(),
                                )
                            }
                        }
                        // The sample library can't add sites, so the section would lead nowhere.
                        if (!account.isDemo) {
                            item("sites") { ShelfHeader("Sites", Modifier.startAlignedReadableWidth().padding(top = 24.dp, bottom = 8.dp)) }
                            item("extensions") { page.chek.app.sources.SourcesSection(account.id, Modifier.startAlignedReadableWidth()) }
                        }
                    }
                }
            }
        }
    }
    ServerEditDialogs(editing, onDismiss = { editing = null }, onRemoved = { router.back() })
}

/**
 * Caps a list's width on a tablet but keeps it at the start, so collections
 * line up under the shelves above them rather than floating in the middle.
 */
private fun Modifier.startAlignedReadableWidth(): Modifier = widthIn(max = ReadableWidth)
