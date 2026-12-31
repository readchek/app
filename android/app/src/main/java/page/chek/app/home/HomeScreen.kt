package page.chek.app.home

import page.chek.app.shared.openServerPublication
import page.chek.app.sources.SeriesCell
import page.chek.app.sources.readingItem
import page.chek.app.reader.SourceChapterRef
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.shared.serverProgress
import page.chek.app.shared.orServer
import page.chek.app.shared.libraryOrder
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.rememberUpdatedState
import page.chek.app.ui.components.LoadingState
import page.chek.app.ui.components.ShapedIcon
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Downloading
import page.chek.app.data.api.PublicationKind
import page.chek.app.shared.DownloadState
import page.chek.app.shared.DownloadStore
import page.chek.app.shared.downloads
import androidx.compose.foundation.layout.Box
import page.chek.app.ui.components.CoverShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import page.chek.app.shared.ShelfHeader
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.asChekError
import page.chek.app.library.Book
import page.chek.app.library.ImportFailureDialog
import page.chek.app.library.Metrics
import page.chek.app.library.PublicationCell
import page.chek.app.library.library
import page.chek.app.library.rememberBookPicker
import page.chek.app.library.statusDetail
import page.chek.app.nav.AppRouter
import page.chek.app.nav.AppTab
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingContent
import page.chek.app.reader.ReadingItem
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import page.chek.app.shared.withoutBottom
import page.chek.app.sources.FollowingShelf
import page.chek.app.sources.follows
import page.chek.app.ui.components.ChekLargeTopBar
import page.chek.app.ui.components.Cover
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.theme.filledButtonColors

/** One cover on a Home shelf, from the device or a server. */
private sealed interface HomeItem {
    val key: String
    val title: String
    val subtitle: String?
    val status: ReadingStatus

    data class Local(val book: Book, override val status: ReadingStatus) : HomeItem {
        override val key get() = book.ref.storageKey
        override val title get() = book.title
        override val subtitle get() = book.authors.ifEmpty { null }
    }

    data class Remote(
        val accountId: String,
        val publication: ChekApi.PublicationSummary,
        override val status: ReadingStatus,
        val progress: ChekApi.Progress? = null,
    ) : HomeItem {
        override val key get() = "server/$accountId/${publication.id}"
        override val title get() = publication.title
        // A series named like its one book says nothing twice.
        override val subtitle get() = publication.series.title.takeUnless { it.equals(publication.title, ignoreCase = true) }
    }

    /** A site chapter you've started, headed by its series as on iOS. */
    data class Site(val chapter: SourceChapterRef, override val status: ReadingStatus) : HomeItem {
        override val key get() = chapter.ref.storageKey
        override val title get() = chapter.seriesTitle
        override val subtitle get() = chapter.chapterTitle
    }
}

/** What you're reading first, then what's new, from the device and every server. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val books by app.library.books.collectAsStateWithLifecycle()
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val order by app.libraryOrder.order.collectAsStateWithLifecycle()
    val known by app.serverProgress.fractions.collectAsStateWithLifecycle()
    val servers by app.homeServers.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val pick = rememberBookPicker()

    // Also when someone else signs in to a library, whose shelves differ.
    val signedInKey = accounts.filter { app.servers.isSignedIn(it.id) }.joinToString { "${it.id}/${it.userName}" }
    val sites by app.homeServers.sites.collectAsStateWithLifecycle()
    LaunchedEffect(signedInKey) {
        // Sites answer slowly, so their shelves load beside the rest rather than holding it up.
        launch { app.homeServers.loadSites() }
        app.homeServers.load()
    }

    val accountIds = accounts.map { it.id }.toSet()
    val continueReading = remember(books, positions, servers, accountIds) { continueReading(books, positions, servers, accountIds) }
    val newBooks = remember(books, positions) {
        books.filter { positions[it.ref.storageKey] == null }.sortedByDescending { it.addedAt }.take(20)
            .map { HomeItem.Local(it, ReadingStatus.New) }
    }
    val signedOut = accounts.filter { !app.servers.isSignedIn(it.id) }
    val follows by app.follows.follows.collectAsStateWithLifecycle()
    val hasShelves = continueReading.isNotEmpty() || newBooks.isNotEmpty() || servers.shelves.isNotEmpty() || sites.isNotEmpty() || follows.isNotEmpty()

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            Column {
                ChekLargeTopBar("Home", scroll) {
                    IconButton(onClick = { router.push(Routes.Settings) }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                }
            }
        },
    ) { padding ->
        val inner = Modifier.padding(padding)
        when {
            // Only truly nothing gets the welcome: finished books still count as a library.
            !hasShelves && accounts.isEmpty() && books.isEmpty() -> HomeStartView(onAddBooks = pick, modifier = inner)
            !hasShelves && signedOut.isNotEmpty() -> EmptyState(
                title = "Signed Out",
                message = if (signedOut.size == 1) "Sign in to ${signedOut[0].name} to keep reading, or add books from your files."
                else "Sign in to your libraries in Shared to keep reading, or add books from your files.",
                icon = Icons.Outlined.AccountCircle,
                actionLabel = if (signedOut.size == 1) "Sign In" else "Open Shared",
                onAction = {
                    if (signedOut.size == 1) router.push(Routes.SignIn(signedOut[0].id)) else router.select(AppTab.Shared)
                },
                modifier = inner,
            )
            !hasShelves && servers.phase == HomeServers.Phase.Loading -> LoadingState(inner)
            !hasShelves && accounts.isEmpty() -> EmptyState(
                title = "All Caught Up",
                message = "You've finished every book in your library. Add more from your files.",
                icon = Icons.Outlined.AutoStories,
                actionLabel = "Add Books",
                onAction = pick,
                modifier = inner,
            )
            !hasShelves -> EmptyState(
                title = "Nothing to Read Yet",
                message = "Look through your libraries in Shared, or add books from your files.",
                icon = Icons.Outlined.AutoStories,
                actionLabel = "Open Shared",
                onAction = { router.select(AppTab.Shared) },
                modifier = inner,
            )
            else -> {
                val refreshing = servers.phase == HomeServers.Phase.Refreshing
                val pull = rememberPullToRefreshState()
                PullToRefreshBox(
                isRefreshing = refreshing,
                state = pull,
                // Expressive's morphing indicator, the same one every loading screen shows.
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(pull, refreshing, Modifier.align(Alignment.TopCenter))
                },
                onRefresh = {
                    scope.launch { app.homeServers.loadSites() }
                    scope.launch { app.homeServers.load(refreshing = true) }
                },
                modifier = Modifier.padding(padding.withoutBottom()).fillMaxSize(),
            ) {
                // A LazyColumn keeps its first visible item in place, so a Continue Reading shelf
                // that appears above Recently Added would sit off screen. Near the top, show it.
                val listState = rememberLazyListState()
                val continueFirst = continueReading.firstOrNull()?.key
                LaunchedEffect(continueFirst) {
                    if (continueFirst != null && listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(Metrics.sectionSpacing),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (continueReading.isNotEmpty()) {
                        item(key = "continue") {
                            Shelf("Continue Reading", continueReading, app, router, featured = true)
                        }
                    }
                    // Where iOS puts it: after what you're reading, before what's new.
                    if (follows.isNotEmpty()) item(key = "following") { FollowingShelf() }
                    if (newBooks.isNotEmpty()) {
                        item(key = "recent") {
                            Shelf("Recently Added", newBooks, app, router, onHeader = { router.select(AppTab.Library) })
                        }
                    }
                    // A shelf per shared library, headed by its name and leading to its screen.
                    val rank = app.libraryOrder.sorted(accounts, order).map { it.id }
                    servers.shelves.sortedBy { rank.indexOf(it.accountId) }.forEach { shelf ->
                        item(key = "server/${shelf.accountId}") {
                            val name = accounts.firstOrNull { it.id == shelf.accountId }?.name ?: shelf.serverName
                            val items = shelf.publications.map { pub ->
                                HomeItem.Remote(
                                    shelf.accountId, pub,
                                    ReadingStatus.of(positions["server/${shelf.accountId}/${pub.id}"]).orServer(known["${shelf.accountId}/${pub.id}"]),
                                )
                            }
                            Shelf(name, items, app, router, onHeader = { router.push(Routes.Server(shelf.accountId)) })
                        }
                    }
                    // What each site you've added shows first, so adding one puts something to read here straight away.
                    sites.forEach { shelf ->
                        item(key = "site/${shelf.accountId}/${shelf.sourceId}") { SiteShelfRow(shelf, router) }
                    }
                }
            }
            }
        }
    }
    ImportFailureDialog()
}

/** Books here and server publications by when you last read them. */
private fun continueReading(
    books: List<Book>,
    positions: Map<String, SavedPosition>,
    servers: HomeServers,
    accountIds: Set<String>,
): List<HomeItem> {
    val dated = mutableListOf<Pair<HomeItem, Long>>()
    for (book in books) {
        val position = positions[book.ref.storageKey] ?: continue
        val status = ReadingStatus.of(position)
        if (status is ReadingStatus.InProgress) dated += HomeItem.Local(book, status) to position.updatedAt
    }
    val seen = mutableSetOf<String>()
    for (e in servers.elsewhere) {
        val key = "server/${e.accountId}/${e.item.publication.id}"
        if (!seen.add(key)) continue
        // A place saved here since is newer than the server's copy.
        val local = positions[key]
        val fraction = local?.progression ?: e.item.progress.locator?.locations?.totalProgression ?: 0.0
        if (fraction >= 0.99) continue
        dated += HomeItem.Remote(e.accountId, e.item.publication, ReadingStatus.InProgress(fraction), e.item.progress) to
            maxOf(e.date, local?.updatedAt ?: 0L)
    }
    // A server that doesn't keep places (the Sample Library keeps them on the device) never
    // lists what you're reading, so a place saved here for a book on a shelf counts too.
    for (shelf in servers.shelves) for (pub in shelf.publications) {
        val key = "server/${shelf.accountId}/${pub.id}"
        val position = positions[key] ?: continue
        if (!seen.add(key)) continue
        val status = ReadingStatus.of(position)
        if (status is ReadingStatus.InProgress) dated += HomeItem.Remote(shelf.accountId, pub, status) to position.updatedAt
    }
    // One entry per series, its latest chapter: the next chapter is a tap away in the
    // series, and a shelf of one series' chapters would crowd out everything else.
    val seriesShown = mutableSetOf<String>()
    positions.values.mapNotNull { p -> p.chapter?.let { it to p } }
        .filter { (chapter, _) -> chapter.serverId in accountIds }
        .sortedByDescending { (_, p) -> p.updatedAt }
        .forEach { (chapter, position) ->
            if (!seriesShown.add("${chapter.serverId}/${chapter.source}/${chapter.seriesId}")) return@forEach
            val status = ReadingStatus.of(position)
            if (status is ReadingStatus.InProgress) dated += HomeItem.Site(chapter, status) to position.updatedAt
        }
    return dated.sortedByDescending { it.second }.take(20).map { it.first }
}

@Composable
private fun Shelf(
    title: String,
    items: List<HomeItem>,
    app: AppContainer,
    router: AppRouter,
    featured: Boolean = false,
    onHeader: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeader(title, onClick = onHeader)
        // A row that snaps cover by cover; what you're reading gets bigger covers. Material's
        // carousels clipped each item to a mask that cut the first letter off captions.
        // A row whose front changes starts over at its start, so a new book never lands off screen.
        val rowState = key(items.firstOrNull()?.key) { rememberLazyListState() }
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
            contentPadding = PaddingValues(horizontal = Metrics.margin),
            modifier = Modifier.fillMaxWidth(),
        ) {
            // When any cover has a progress line, the rest keep its room, so captions stay in a row.
            val reservesProgress = items.any { it.status is ReadingStatus.InProgress }
            items(items, key = { it.key }) { item ->
                HomeCell(
                    item, app, router, featured = featured,
                    modifier = Modifier.width(if (featured) Metrics.featuredCoverWidth else Metrics.shelfCoverWidth),
                    reservesProgress = reservesProgress,
                )
            }
        }
    }
}

/** How far you are, under the cover, as server shelves show it. */
@Composable
fun ShelfProgress(status: ReadingStatus, reserves: Boolean = false) {
    if (status !is ReadingStatus.InProgress) {
        if (reserves) Spacer(Modifier.height(6.dp + ShelfProgressHeight))
        return
    }
    LinearProgressIndicator(
        progress = { status.fraction.toFloat() },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(ShelfProgressHeight),
        // No stop dot: under a cover it reads as a stray mark, not the end of the book.
        drawStopIndicator = {},
    )
}

private val ShelfProgressHeight = 4.dp

@Composable
private fun HomeCell(
    item: HomeItem,
    app: AppContainer,
    router: AppRouter,
    featured: Boolean,
    modifier: Modifier,
    coverModifier: Modifier = Modifier,
    captionAlpha: Float = 1f,
    reservesProgress: Boolean = false,
) {
    // A site chapter's cell is its series, so which chapter you're on is the one thing
    // worth saying, as on iOS; its bar shows how far.
    val detail = if (item is HomeItem.Site) item.subtitle else statusDetail(item.status, item.subtitle, featured)
    when (item) {
        is HomeItem.Local -> PublicationCell(
            title = item.title,
            detail = detail,
            onClick = { router.open(app.library.readingItem(item.book)) },
            modifier = modifier,
            captionAlpha = captionAlpha,
        ) {
            Column {
                Cover(item.book.coverFile(app.library.root), item.title, coverModifier)
                ShelfProgress(item.status, reservesProgress)
            }
        }
        is HomeItem.Site -> {
            val chapter = item.chapter
            val client: ChekClient? = remember(chapter.serverId) { app.servers.client(chapter.serverId) }
            PublicationCell(
                title = item.title,
                detail = detail,
                // Read through the same opener as the series screen, so it starts at the saved place.
                onClick = { router.open(app.readingItem(chapter)) },
                modifier = modifier,
                captionAlpha = captionAlpha,
            ) {
                Column {
                    Cover(chapter.seriesCoverPath?.let { client?.sourceImageUrl(it) }, item.title, coverModifier, client = client)
                    ShelfProgress(item.status, reservesProgress)
                }
            }
        }
        is HomeItem.Remote -> {
            val scope = rememberCoroutineScope()
            val client: ChekClient? = remember(item.accountId) { app.servers.client(item.accountId) }
            val pub = item.publication
            val downloads by app.downloads.states.collectAsStateWithLifecycle()
            val haptics = LocalHapticFeedback.current
            var menu by remember { mutableStateOf(false) }
            // As on iOS, a server comic's cover offers its download on a long press.
            val downloadable = pub.available && pub.kind == PublicationKind.Comic
            Box(modifier) {
                PublicationCell(
                    title = item.title,
                    detail = detail,
                    enabled = pub.available,
                    // Through the shared opener, so a kept download opens offline.
                    onClick = { scope.launch { app.openServerPublication(router, item.accountId, pub) } },
                    onLongClick = if (downloadable) ({
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    }) else null,
                    captionAlpha = captionAlpha,
                ) {
                    Column {
                        Cover(if (pub.hasCover && client != null) client.coverUrl(pub.id) else null, item.title, coverModifier, client = client)
                        ShelfProgress(item.status, reservesProgress)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    when (downloads[DownloadStore.key(item.accountId, pub.id)] ?: DownloadState.None) {
                        DownloadState.Downloaded -> DropdownMenuItem(
                            text = { Text("Remove Download") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menu = false; scope.launch { app.downloads.remove(item.accountId, pub.id) } },
                        )
                        DownloadState.Downloading -> DropdownMenuItem(
                            text = { Text("Downloading…") },
                            leadingIcon = { Icon(Icons.Outlined.Downloading, null) },
                            enabled = false,
                            onClick = {},
                        )
                        else -> DropdownMenuItem(
                            text = { Text("Download") },
                            leadingIcon = { Icon(Icons.Outlined.Download, null) },
                            onClick = { menu = false; app.downloads.download(item.accountId, pub) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Home before there's anything to read. Your own books are the one path
 * that always works, so adding them leads; a shared library and the
 * sample library follow.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeStartView(onAddBooks: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(SampleOpening.Idle) }
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ShapedIcon(Icons.Outlined.AutoStories, Modifier.padding(bottom = 8.dp))
        Text("Welcome to Chek", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Add books and comics from your files, or add a library someone shares with you. You can also open the sample library to look around.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 400.dp),
        )
        // Your own books always work, so they get the filled button; the rest follow quieter.
        Button(
            onClick = onAddBooks,
            colors = filledButtonColors(),
            shapes = ButtonDefaults.shapes(),
            contentPadding = ButtonDefaults.MediumContentPadding,
            modifier = Modifier.padding(top = 16.dp).heightIn(min = ButtonDefaults.MediumContainerHeight).widthIn(min = 220.dp),
        ) { Text("Add Books", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight)) }
        OutlinedButton(
            onClick = { router.push(Routes.AddServer) },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.widthIn(min = 220.dp),
        ) { Text("Add Shared Library") }
        TextButton(
            shapes = ButtonDefaults.shapes(),
            enabled = opening == SampleOpening.Idle,
            onClick = {
                opening = SampleOpening.Opening
                scope.launch {
                    try {
                        val account = app.servers.addDemo()
                        router.push(Routes.Server(account.id))
                    } catch (e: Exception) {
                        val error = e.asChekError()
                        router.openingFailure = "Couldn't Open Sample Library" to error.recovery
                    } finally {
                        opening = SampleOpening.Idle
                    }
                }
            },
        ) {
            if (opening == SampleOpening.Opening) {
                LoadingIndicator(Modifier.size(24.dp))
            } else {
                Text("Open Sample Library")
            }
        }
    }
}

private enum class SampleOpening { Idle, Opening }

/** A site's shelf: its name leading to everything it has, then the series it shows first. */
@Composable
private fun SiteShelfRow(shelf: SiteShelf, router: AppRouter) {
    val app = LocalApp.current
    val client: ChekClient? = remember(shelf.accountId) { app.servers.client(shelf.accountId) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeader(shelf.sourceName, onClick = { router.push(Routes.Source(shelf.accountId, shelf.sourceId, shelf.sourceName)) })
        val rowState = rememberLazyListState()
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
            contentPadding = PaddingValues(horizontal = Metrics.margin),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(shelf.series, key = { it.id }) { series ->
                SeriesCell(
                    series,
                    client,
                    Modifier.width(Metrics.shelfCoverWidth).clickable {
                        router.push(Routes.SourceSeries(shelf.accountId, shelf.sourceId, series.id, series.title))
                    },
                )
            }
        }
    }
}
