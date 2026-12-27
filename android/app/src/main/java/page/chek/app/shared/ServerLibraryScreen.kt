package page.chek.app.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.NoAccounts
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.search
import page.chek.app.data.api.series
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.progress
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.Cover
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadingState

/** A server library's series as a grid of covers, loaded as you scroll. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerLibraryScreen(route: Routes.ServerLibrary) {
    val app = LocalApp.current
    val client = app.servers.client(route.accountId)
    var query by rememberSaveable { mutableStateOf("") }
    // The query the results are for, which changes once you pause.
    var submitted by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) delay(300)
        submitted = trimmed
    }
    val series = viewModel(key = "library-${route.accountId}-${route.libraryId}") {
        PagedList<ChekApi.Series>({ it.id }) { cursor -> app.servers.withSession(route.accountId) { it.series(route.libraryId, cursor) } }
    }
    LaunchedEffect(series) { series.loadIfNeeded() }

    Scaffold(
        topBar = {
            Column {
                ChekTopBar(route.name)
                // Always shown: hidden away, nobody would know a library can be searched.
                SearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            query = query,
                            onQueryChange = { query = it },
                            onSearch = { submitted = it.trim() },
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text("Search ${route.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (query.isNotEmpty()) ({
                                IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Clear, "Clear") }
                            }) else null,
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                ) {}
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (submitted.isNotEmpty()) {
                val found = viewModel(key = "library-search-${route.accountId}-${route.libraryId}-$submitted") {
                    PagedList<ChekApi.PublicationSummary>({ it.id }) { cursor ->
                        app.servers.withSession(route.accountId) { it.search(submitted, route.libraryId, cursor) }
                    }
                }
                LaunchedEffect(found) { found.loadIfNeeded() }
                PublicationList(route.accountId, client, found, showsSeries = true, emptyTitle = "No Results", emptyMessage = "Nothing matches “$submitted”.")
            } else {
                SeriesGrid(route.accountId, client, series)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeriesGrid(accountId: String, client: ChekClient?, series: PagedList<ChekApi.Series>) {
    val router = LocalRouter.current
    PagedOverlay(series, accountId, emptyTitle = "No Series", emptyMessage = "There are no series here yet.") {
        ExpressiveRefreshBox(isRefreshing = false, onRefresh = { series.reload() }) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(gridCoverMinWidth(108.dp)),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(series.items, key = { _, it -> it.id }) { index, item ->
                    LaunchedEffect(index) { series.loadMore(index) }
                    Column(
                        Modifier.clip(MaterialTheme.shapes.medium).clickable {
                            router.push(Routes.Series(accountId, item.id, item.title, item.publicationCount.toInt()))
                        },
                    ) {
                        Cover(item.coverPublicationId?.let { client?.coverUrl(it) }, item.title, client = client)
                        Text(
                            item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            countLabel(item.publicationCount.toInt(), areComics = false),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (series.phase == PagedPhase.LoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) { MoreSpinner() }
                }
            }
        }
    }
}

/** A paged list of publications as rows, opening each in the reader. */
@Composable
fun PublicationList(
    accountId: String,
    client: ChekClient?,
    list: PagedList<ChekApi.PublicationSummary>,
    showsSeries: Boolean,
    emptyTitle: String,
    emptyMessage: String,
) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val known by app.serverProgress.fractions.collectAsStateWithLifecycle()
    PagedOverlay(list, accountId, emptyTitle, emptyMessage) {
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list.items, key = { _, it -> it.id }) { index, pub ->
                LaunchedEffect(index) { list.loadMore(index) }
                PublicationRow(
                    accountId, client, pub,
                    status = ReadingStatus.of(positions[PublicationRef.Server(accountId, pub.id).storageKey])
                        .orServer(known[DownloadStore.key(accountId, pub.id)]),
                    showsSeries = showsSeries,
                    onOpen = { scope.launch { app.openServerPublication(router, accountId, pub) } },
                )
            }
            if (list.phase == PagedPhase.LoadingMore) item { MoreSpinner() }
        }
    }
}

/**
 * The loading, failed and empty states every paged screen shares. A
 * session that ended offers to sign in, and the list loads again once
 * you have.
 */
@Composable
fun <T> PagedOverlay(list: PagedList<T>, accountId: String, emptyTitle: String, emptyMessage: String, content: @Composable () -> Unit) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val signedIn = remember(accounts) { app.servers.isSignedIn(accountId) }
    LaunchedEffect(signedIn) {
        if (signedIn && list.phase is PagedPhase.Failed) list.reload()
    }
    when (val phase = list.phase) {
        PagedPhase.Idle, PagedPhase.Loading -> if (list.items.isEmpty()) LoadingState() else content()
        is PagedPhase.Failed -> if (phase.error is ChekError.Unauthorized || !signedIn) {
            EmptyState(
                title = "Signed Out",
                message = "Sign in to keep reading.",
                icon = Icons.Outlined.NoAccounts,
                actionLabel = "Sign In",
                onAction = { router.push(Routes.SignIn(accountId)) },
            )
        } else {
            ErrorState(phase.error, onRetry = { list.reload() })
        }
        PagedPhase.Complete -> if (list.items.isEmpty()) {
            EmptyState(emptyTitle, emptyMessage, icon = Icons.Outlined.LibraryBooks)
        } else content()
        else -> content()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoreSpinner() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

/** "12 comics" for a series of comics, "12 books" for one of books or of both. */
fun countLabel(count: Int, areComics: Boolean): String = when {
    areComics -> if (count == 1) "1 comic" else "$count comics"
    else -> if (count == 1) "1 book" else "$count books"
}
