package page.chek.app.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.PublicationKind
import page.chek.app.data.api.publications
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.progress
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.Cover
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import page.chek.app.ui.theme.filledButtonColors

/** A series on a server: its cover, a button to read on, then every volume or chapter in order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesScreen(route: Routes.Series) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val client = app.servers.client(route.accountId)
    val list = viewModel(key = "series-${route.accountId}-${route.seriesId}") {
        PagedList<ChekApi.PublicationSummary>({ it.id }) { cursor ->
            app.servers.withSession(route.accountId) { it.publications(route.seriesId, cursor) }
        }
    }
    LaunchedEffect(list) { list.loadIfNeeded() }
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val serverFractions by app.serverProgress.fractions.collectAsStateWithLifecycle()
    // Places saved on other devices show here too, not only this one's.
    LaunchedEffect(list.items.size) { app.serverProgress.fetch(route.accountId, list.items.map { it.id }) }
    fun status(pub: ChekApi.PublicationSummary) =
        ReadingStatus.of(positions[PublicationRef.Server(route.accountId, pub.id).storageKey])
            .orServer(serverFractions[DownloadStore.key(route.accountId, pub.id)])
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    // The header names the series, so the bar only does once it scrolls away.
    val headerGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { ChekTopBar(route.title, scrollBehavior, titleVisible = headerGone || list.items.isEmpty()) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding.withoutBottom()).fillMaxSize()) {
            PagedOverlay(list, route.accountId, emptyTitle = "Empty Series", emptyMessage = "This series is empty.") {
                ExpressiveRefreshBox(isRefreshing = false, onRefresh = { list.reload() }) {
                    LazyColumn(Modifier.readableWidth().fillMaxSize(), state = listState, contentPadding = padding.bottomOnly(24.dp)) {
                        list.items.firstOrNull()?.let { first ->
                            item("header") {
                                val items = list.items
                                SeriesHeader(
                                    accountId = route.accountId,
                                    client = client,
                                    title = route.title,
                                    // What's loaded once that's all of it, since books may have been added since.
                                    count = if (list.phase == PagedPhase.Complete) items.size else maxOf(route.count, items.size),
                                    areComics = items.all { it.kind == PublicationKind.Comic },
                                    coverId = first.id,
                                    next = nextToRead(items, ::status),
                                    ids = items.map { it.id },
                                    unread = items.filter { it.available && status(it) != ReadingStatus.Finished },
                                    onOpen = { pub -> scope.launch { app.openServerPublication(router, route.accountId, pub) } },
                                )
                            }
                        }
                        itemsIndexed(list.items, key = { _, it -> it.id }) { index, pub ->
                            LaunchedEffect(index) { list.loadMore(index) }
                            PublicationRow(
                                route.accountId, client, pub, status(pub), showsSeries = false,
                                onOpen = { scope.launch { app.openServerPublication(router, route.accountId, pub) } },
                            )
                        }
                        if (list.phase == PagedPhase.LoadingMore) item { MoreSpinner() }
                    }
                }
            }
        }
    }
}

/** The one you're partway through, or else the first after the last you finished. */
private fun nextToRead(
    items: List<ChekApi.PublicationSummary>,
    status: (ChekApi.PublicationSummary) -> ReadingStatus,
): Pair<ChekApi.PublicationSummary, ReadingStatus>? {
    items.lastOrNull { status(it) is ReadingStatus.InProgress }?.let { return it to status(it) }
    val lastFinished = items.indexOfLast { status(it) == ReadingStatus.Finished }
    val next = items.getOrNull(lastFinished + 1) ?: return null
    return next to status(next)
}

/** "Start Reading", or "Continue Chapter 12" when the title is short enough. */
fun continueLabel(title: String?, isNew: Boolean): String {
    if (isNew) return "Start Reading"
    var text = title?.trim().orEmpty()
    if (text.isEmpty()) return "Continue Reading"
    val colon = text.indexOf(':')
    if (colon in 0..14) text = text.substring(0, colon)
    return if (text.length <= 14) "Continue $text" else "Continue Reading"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeriesHeader(
    accountId: String,
    client: ChekClient?,
    title: String,
    count: Int,
    areComics: Boolean,
    coverId: Long,
    next: Pair<ChekApi.PublicationSummary, ReadingStatus>?,
    ids: List<Long>,
    unread: List<ChekApi.PublicationSummary>,
    onOpen: (ChekApi.PublicationSummary) -> Unit,
) {
    val app = LocalApp.current
    val downloads by app.downloads.states.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var confirmingAll by remember { mutableStateOf(false) }
    val pending = unread.filter { DownloadStore.key(accountId, it.id) !in downloads }
    val kept = ids.filter { downloads[DownloadStore.key(accountId, it)] == DownloadState.Downloaded }

    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Title beside the top of the cover, as a title page lays out.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Cover(client?.coverUrl(coverId), title, Modifier.width(120.dp), client = client)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(countLabel(count, areComics), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (next != null) {
                Button(
                    onClick = { onOpen(next.first) },
                    colors = filledButtonColors(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).heightIn(min = ButtonDefaults.MinHeight + 8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(ButtonDefaults.IconSize))
                    Text(
                        continueLabel(next.first.title, next.second == ReadingStatus.New),
                        Modifier.padding(start = ButtonDefaults.IconSpacing),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // A split button: the main half downloads the next few unread,
            // the arrow opens every other choice.
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.TonalLeadingButton(
                        onClick = { pending.take(5).forEach { app.downloads.download(accountId, it) } },
                        enabled = pending.isNotEmpty(),
                        modifier = Modifier.heightIn(min = ButtonDefaults.MinHeight + 8.dp),
                    ) {
                        Icon(Icons.Outlined.FileDownload, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                        Text("Download", Modifier.padding(start = ButtonDefaults.IconSpacing), maxLines = 1)
                    }
                },
                trailingButton = {
                    Box {
                        SplitButtonDefaults.TonalTrailingButton(
                            checked = menu,
                            onCheckedChange = { menu = it },
                            modifier = Modifier.heightIn(min = ButtonDefaults.MinHeight + 8.dp),
                        ) {
                            val rotation by animateFloatAsState(if (menu) 180f else 0f, label = "arrow")
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "More Download Options",
                                modifier = Modifier.size(SplitButtonDefaults.TrailingIconSize).graphicsLayer { rotationZ = rotation },
                            )
                        }
                        DownloadMenu(menu, { menu = false }, pending, kept, accountId, onAll = { confirmingAll = true })
                    }
                },
            )
        }
        // Downloads in this series as one wavy bar: how many of the ones
        // asked for are on the device.
        val downloading = ids.count { downloads[DownloadStore.key(accountId, it)] == DownloadState.Downloading }
        AnimatedVisibility(downloading > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val fraction by animateFloatAsState(
                    kept.size.toFloat() / (kept.size + downloading).coerceAtLeast(1),
                    label = "downloaded",
                )
                LinearWavyProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Downloading $downloading of ${kept.size + downloading}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirmingAll) {
        AlertDialog(
            onDismissRequest = { confirmingAll = false },
            title = { Text("Download ${pending.size} ${if (areComics) "Comics" else "Books"}?") },
            text = { Text("They download while Chek is open and stay on this device until you remove them.") },
            confirmButton = {
                TextButton(onClick = { confirmingAll = false; pending.forEach { app.downloads.download(accountId, it) } }) { Text("Download All") }
            },
            dismissButton = { TextButton(onClick = { confirmingAll = false }) { Text("Cancel") } },
        )
    }
}

/** Every download choice for a series, under the split button's arrow. */
@Composable
private fun DownloadMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    pending: List<ChekApi.PublicationSummary>,
    kept: List<Long>,
    accountId: String,
    onAll: () -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (pending.isEmpty()) {
            DropdownMenuItem(text = { Text("Nothing Left to Download") }, onClick = {}, enabled = false)
        } else {
            DropdownMenuItem(
                text = { Text("Next ${minOf(pending.size, 5)} Unread") },
                onClick = { onDismiss(); pending.take(5).forEach { app.downloads.download(accountId, it) } },
            )
        }
        DropdownMenuItem(
            text = { Text("All Unread") },
            enabled = pending.size > 5,
            onClick = {
                onDismiss()
                if (pending.size > 10) onAll()
                else pending.forEach { app.downloads.download(accountId, it) }
            },
        )
        if (kept.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text(if (kept.size == 1) "Remove 1 Download" else "Remove ${kept.size} Downloads", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { onDismiss(); scope.launch { kept.forEach { app.downloads.remove(accountId, it) } } },
            )
        }
    }
}
