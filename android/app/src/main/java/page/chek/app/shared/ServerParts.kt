package page.chek.app.shared

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import page.chek.app.library.CoverCaption
import page.chek.app.library.Metrics
import page.chek.app.home.ShelfProgress
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import page.chek.app.ui.components.CoverAspect
import page.chek.app.ui.components.CoverShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import page.chek.app.data.api.PublicationKind
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekClient
import page.chek.app.data.servers.ServerAccount
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.progress
import page.chek.app.ui.components.Cover

/** A change to a server that needs a question answered first. */
sealed interface ServerEdit {
    val account: ServerAccount
    data class Rename(override val account: ServerAccount) : ServerEdit
    data class Remove(override val account: ServerAccount) : ServerEdit
}

/**
 * Rename, sign in or out, change user, and remove: what you can do to a
 * server, shared by its row's menu and its own screen's overflow menu.
 */
@Composable
fun ServerMenuItems(account: ServerAccount, isSignedIn: Boolean, onEdit: (ServerEdit) -> Unit, onDone: () -> Unit) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    if (account.isDemo) {
        DropdownMenuItem(
            text = { Text("Close Sample Library") },
            leadingIcon = { Icon(Icons.Outlined.Close, null) },
            onClick = {
                onDone()
                scope.launch {
                    app.forgetPerson(account.id)
                    app.servers.remove(account.id)
                }
            },
        )
        return
    }
    DropdownMenuItem(
        text = { Text("Rename") },
        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
        onClick = { onDone(); onEdit(ServerEdit.Rename(account)) },
    )
    if (isSignedIn) {
        DropdownMenuItem(
            text = { Text("Change User") },
            leadingIcon = { Icon(Icons.Outlined.Group, null) },
            onClick = { onDone(); router.push(Routes.SignIn(account.id, changeUser = true)) },
        )
        DropdownMenuItem(
            text = { Text("Sign Out") },
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
            onClick = { onDone(); scope.launch { app.servers.signOut(account.id) } },
        )
    } else {
        DropdownMenuItem(
            text = { Text("Sign In") },
            leadingIcon = { Icon(Icons.Outlined.AccountCircle, null) },
            onClick = { onDone(); router.push(Routes.SignIn(account.id)) },
        )
    }
    HorizontalDivider()
    DropdownMenuItem(
        text = { Text("Remove…", color = MaterialTheme.colorScheme.error) },
        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
        onClick = { onDone(); onEdit(ServerEdit.Remove(account)) },
    )
}

/** The rename prompt and the removal confirmation for [ServerEdit]. */
@Composable
fun ServerEditDialogs(editing: ServerEdit?, onDismiss: () -> Unit, onRemoved: () -> Unit = {}) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    when (editing) {
        null -> Unit
        is ServerEdit.Rename -> {
            var name by remember(editing) { mutableStateOf(editing.account.name) }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Rename Library") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("This name is only shown on this device.")
                        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank(),
                        onClick = { app.servers.rename(editing.account.id, name.trim()); onDismiss() },
                    ) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }
        is ServerEdit.Remove -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Remove “${editing.account.name}”?") },
            text = { Text("Its downloads are deleted from this device. Your reading positions are kept on the library.") },
            confirmButton = {
                TextButton(onClick = {
                    val id = editing.account.id
                    onDismiss()
                    onRemoved()
                    scope.launch {
                        app.forgetPerson(id)
                        app.servers.remove(id)
                    }
                }) { Text("Remove Library", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
}

/** A small labelled section header, as every list in the app uses. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/**
 * How a shelf is headed: a small primary label where it's one group among
 * others (search results), or a shelf title like Home's, with bigger covers
 * for what you're reading.
 */
enum class ShelfStyle { Section, Shelf, Featured }

/** A shelf's title, as Home and a library's home head their rows of covers. */
@Composable
fun ShelfHeader(title: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Metrics.margin, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
        if (onClick != null) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Where a library's shelves will be while it loads, so nothing jumps when they arrive. */
@Composable
fun PlaceholderShelf(featured: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .padding(horizontal = Metrics.margin, vertical = 6.dp)
                .size(width = 140.dp, height = 16.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        )
        Row(
            Modifier.padding(horizontal = Metrics.margin),
            horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
        ) {
            repeat(4) {
                Box(
                    Modifier
                        .width(if (featured) Metrics.featuredCoverWidth else Metrics.shelfCoverWidth)
                        .aspectRatio(CoverAspect)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CoverShape),
                )
            }
        }
    }
}

/** A row of covers that scrolls sideways. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PublicationShelf(
    title: String,
    accountId: String,
    client: ChekClient?,
    items: List<ChekApi.PublicationSummary>,
    serverProgress: Map<Long, Double> = emptyMap(),
    trailing: @Composable (() -> Unit)? = null,
    style: ShelfStyle = ShelfStyle.Section,
    onOpen: (ChekApi.PublicationSummary) -> Unit,
) {
    val app = LocalApp.current
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val known by app.serverProgress.fractions.collectAsStateWithLifecycle()
    Column(
        Modifier.padding(top = if (style == ShelfStyle.Section) 0.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(if (style == ShelfStyle.Section) 0.dp else 10.dp),
    ) {
        if (style == ShelfStyle.Section) SectionHeader(title, trailing = trailing) else ShelfHeader(title)
        // A row that snaps cover by cover. An uncontained carousel clipped each item to
        // its mask, which cut the first letter off captions.
        val rowState = rememberLazyListState()
        // When any cover has a progress line, the rest keep its room, so captions stay in a row.
        val reservesProgress = items.any { pub ->
            ReadingStatus.of(positions[PublicationRef.Server(accountId, pub.id).storageKey])
                .orServer(serverProgress[pub.id] ?: known[DownloadStore.key(accountId, pub.id)]) is ReadingStatus.InProgress
        }
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(rowState, SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
            contentPadding = PaddingValues(horizontal = Metrics.margin),
        ) {
            items(items, key = { it.id }) { pub ->
                val status = ReadingStatus.of(positions[PublicationRef.Server(accountId, pub.id).storageKey])
                    .orServer(serverProgress[pub.id] ?: known[DownloadStore.key(accountId, pub.id)])
                val haptics = LocalHapticFeedback.current
                val scope = rememberCoroutineScope()
                val downloads by app.downloads.states.collectAsStateWithLifecycle()
                var menu by remember { mutableStateOf(false) }
                // As on iOS, a comic's cover offers its download on a long press.
                val downloadable = pub.available && pub.kind == PublicationKind.Comic && client != null
                Box {
                Column(
                    Modifier.width(if (style == ShelfStyle.Featured) Metrics.featuredCoverWidth else Metrics.shelfCoverWidth).combinedClickable(
                        onClick = { onOpen(pub) },
                        onLongClickLabel = "Download options",
                        onLongClick = if (downloadable) ({
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            menu = true
                        }) else null,
                    ),
                ) {
                    Cover(client?.coverUrl(pub.id), pub.title, client = client)
                    ShelfProgress(status, reservesProgress)
                    // The same caption every shelf and grid uses.
                    CoverCaption(pub.title, pub.series.title, Modifier.padding(top = 6.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    when (downloads[DownloadStore.key(accountId, pub.id)] ?: DownloadState.None) {
                        DownloadState.Downloaded -> DropdownMenuItem(
                            text = { Text("Remove Download") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menu = false; scope.launch { app.downloads.remove(accountId, pub.id) } },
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
                            onClick = { menu = false; app.downloads.download(accountId, pub) },
                        )
                    }
                }
                }
            }
        }
    }
}

/** This device's status, or the server's when this device hasn't opened it. */
fun ReadingStatus.orServer(fraction: Double?): ReadingStatus =
    if (this == ReadingStatus.New && fraction != null) {
        if (fraction >= 0.99) ReadingStatus.Finished else ReadingStatus.InProgress(fraction)
    } else this

fun ReadingStatus.label(): String? = when (this) {
    ReadingStatus.New -> null
    ReadingStatus.Finished -> "Finished"
    is ReadingStatus.InProgress -> "${(fraction * 100).toInt().coerceIn(1, 99)}% read"
}

/**
 * One publication as a row: a small cover, its title and number, how far
 * you are, and a download control.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PublicationRow(
    accountId: String,
    client: ChekClient?,
    pub: ChekApi.PublicationSummary,
    status: ReadingStatus,
    showsSeries: Boolean,
    onOpen: () -> Unit,
) {
    val app = LocalApp.current
    val downloads by app.downloads.states.collectAsStateWithLifecycle()
    val download = downloads[DownloadStore.key(accountId, pub.id)] ?: DownloadState.None
    val scope = rememberCoroutineScope()
    val detail = listOfNotNull(
        if (showsSeries) pub.series.title.takeUnless { it.equals(pub.title, ignoreCase = true) } else pub.numberLabel?.takeIf { it != pub.title },
        status.label(),
        if (!pub.available) "Unavailable" else null,
    ).joinToString(" · ")
    ListItem(
        modifier = Modifier.clickable(enabled = pub.available || download == DownloadState.Downloaded, onClick = onOpen),
        leadingContent = { Cover(client?.coverUrl(pub.id), pub.title, Modifier.width(44.dp), client = client) },
        headlineContent = { Text(pub.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (detail.isNotEmpty()) ({ Text(detail, maxLines = 1) }) else null,
        trailingContent = {
            when (download) {
                DownloadState.Downloading -> CircularWavyProgressIndicator(Modifier.padding(12.dp).size(24.dp))
                DownloadState.Downloaded -> IconButton(onClick = { scope.launch { app.downloads.remove(accountId, pub.id) } }) {
                    Icon(Icons.Outlined.DownloadForOffline, "Remove Download of ${pub.title}", tint = MaterialTheme.colorScheme.primary)
                }
                else -> if (pub.available) {
                    IconButton(onClick = { app.downloads.download(accountId, pub) }) {
                        Icon(Icons.Outlined.FileDownload, "Download ${pub.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    )
}
