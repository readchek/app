@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.sources

import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import page.chek.app.data.api.ChekError

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import page.chek.app.shared.ReadableWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.SourceSeriesItem
import page.chek.app.data.api.asChekError
import page.chek.app.data.api.searchSource
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.Cover
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadingState

/** Where a paged list of a site's series is. */
sealed interface PagePhase {
    data object Loading : PagePhase
    data object Idle : PagePhase
    data object LoadingMore : PagePhase
    data object Complete : PagePhase
    data class Failed(val error: Throwable) : PagePhase
}

/** One query's series from a site, a page at a time. Pages count from 1. */
@Stable
class SourceSeriesList(private val app: AppContainer, private val account: String, private val source: String, val query: String) {
    var items by mutableStateOf(emptyList<SourceSeriesItem>())
        private set
    var phase by mutableStateOf<PagePhase>(PagePhase.Loading)
        private set
    private var nextPage: Int? = 1

    suspend fun reload() {
        nextPage = 1
        if (items.isEmpty()) phase = PagePhase.Loading
        load(replace = true)
    }

    suspend fun loadMore() {
        if (phase != PagePhase.Idle) return
        phase = PagePhase.LoadingMore
        load(replace = false)
    }

    private suspend fun load(replace: Boolean) {
        val page = nextPage ?: run { phase = PagePhase.Complete; return }
        try {
            val result = app.servers.withSession(account) { it.searchSource(source, query, page) }
            val seen = if (replace) emptySet() else items.map { it.id }.toSet()
            items = (if (replace) emptyList() else items) + result.items.filter { it.id !in seen }
            nextPage = if (result.hasMore && result.items.isNotEmpty()) page + 1 else null
            phase = if (nextPage == null) PagePhase.Complete else PagePhase.Idle
        } catch (e: Exception) {
            // A failure to load more keeps what's shown.
            phase = if (items.isEmpty() || replace) PagePhase.Failed(e.asChekError()) else PagePhase.Idle.also { nextPage = null }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceScreen(route: Routes.Source) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val client = remember(route.accountId) { app.servers.client(route.accountId) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    // Only changes once typing pauses, so each keystroke doesn't send the site to its site.
    var submitted by rememberSaveable { mutableStateOf("") }
    val list = remember(route.accountId, route.extensionId, submitted) {
        SourceSeriesList(app, route.accountId, route.extensionId, submitted)
    }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) delay(600)
        submitted = trimmed
    }
    LaunchedEffect(list) { list.reload() }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { ChekTopBar(route.name, scrollBehavior) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // A filled pill like Material 3's search bar, without its full-screen takeover.
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search ${route.name}") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Clear, "Clear") }
                },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitted = query.trim() }),
                // Capped on tablets but kept at the start, over the grid's first covers, rather than floating in the middle.
                modifier = Modifier.widthIn(max = ReadableWidth).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val downloadStates by app.chapterDownloads.states.collectAsState()
            val downloaded = remember(downloadStates, route.accountId, route.extensionId) {
                app.chapterDownloads.downloadedSeries(route.accountId, route.extensionId)
            }
            val openSeries = { item: SourceSeriesItem -> router.push(Routes.SourceSeries(route.accountId, route.extensionId, item.id, item.title)) }
            when (val phase = list.phase) {
                PagePhase.Loading -> LoadingState()
                // Offline, what's downloaded is still there to read.
                is PagePhase.Failed -> Column {
                    if (downloaded.isNotEmpty()) DownloadedShelf(downloaded, client, openSeries, inset = 16.dp)
                    // The server refuses a site its administrator turned off.
                    if ((phase.error as? ChekError.Server)?.status == 403) {
                        EmptyState(title = "Site Turned Off", message = "The library's administrator turned this site off.", icon = Icons.Outlined.Lock)
                    } else {
                        ErrorState(phase.error, onRetry = { scope.launch { list.reload() } })
                    }
                }
                else -> if (list.items.isEmpty()) {
                    if (list.query.isNotEmpty()) {
                        EmptyState(title = "No Results", message = "Nothing here matches your search.", icon = Icons.Outlined.Search)
                    } else {
                        EmptyState(title = "No Series", message = "This site has no series to show.")
                    }
                } else {
                    var refreshing by remember { mutableStateOf(false) }
                    RefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { scope.launch { refreshing = true; list.reload(); refreshing = false } },
                    ) {
                        SeriesGrid(
                            list, client,
                            header = if (downloaded.isNotEmpty() && list.query.isEmpty()) ({ DownloadedShelf(downloaded, client, openSeries, inset = 0.dp) }) else null,
                            onOpen = openSeries,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesGrid(
    list: SourceSeriesList,
    client: ChekClient?,
    header: (@Composable () -> Unit)? = null,
    onOpen: (SourceSeriesItem) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (header != null) {
            item(key = "downloaded", span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        itemsIndexed(list.items, key = { _, item -> item.id }) { index, item ->
            if (index >= list.items.size - 6) {
                LaunchedEffect(list.items.size) { list.loadMore() }
            }
            SeriesCell(item, client, Modifier.clip(MaterialTheme.shapes.small).clickable { onOpen(item) })
        }
        if (list.phase == PagePhase.LoadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            }
        }
    }
}

@Composable
internal fun SeriesCell(item: SourceSeriesItem, client: ChekClient?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Cover(
            model = item.coverUrl?.let { path -> client?.sourceImageUrl(path) },
            title = item.title,
            client = client,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(item.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Marked beside the title rather than on the cover, so nothing covers the art.
        if (item.isMature) {
            Text(
                "18+",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { contentDescription = "For adults" },
            )
        }
    }
}

/** The series with downloaded chapters, as a shelf above the site's own listing. */
@Composable
private fun DownloadedShelf(series: List<SourceSeriesItem>, client: ChekClient?, onOpen: (SourceSeriesItem) -> Unit, inset: androidx.compose.ui.unit.Dp) {
    // [inset] is 0 inside the grid, whose own padding already lines it up with the covers.
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Headed like Home's shelves, so a row of covers reads the same everywhere.
        Text("Downloaded", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = inset))
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(series.size, key = { series[it].id }) { index ->
                val item = series[index]
                SeriesCell(item, client, Modifier.width(104.dp).clip(MaterialTheme.shapes.small).clickable { onOpen(item) })
            }
        }
    }
}
