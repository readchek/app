@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.sources

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import page.chek.app.library.Metrics
import page.chek.app.shared.readableWidth

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import page.chek.app.settings.groupedRow
import page.chek.app.settings.groupedItemColors
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.sourceDate
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.Cover
import page.chek.app.ui.components.EmptyState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One new chapter, with the series it's in. */
private data class UpdateEntry(val follow: FollowedSeries, val chapter: NewChapter) {
    /** When it came out, or when a check found it when the site gives no date. */
    val day: LocalDate
        get() = (sourceDate(chapter.published) ?: Instant.ofEpochMilli(chapter.foundAt)).atZone(ZoneId.systemDefault()).toLocalDate()
}

/**
 * The series you follow: every chapter of theirs you haven't seen yet,
 * newest first and grouped by day, then the series themselves.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun UpdatesScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val follows by app.follows.follows.collectAsState()
    val isChecking by app.follows.isChecking.collectAsState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(Unit) { app.follows.checkForNewChapters() }

    val entries = follows
        .flatMap { follow -> follow.unseen.map { UpdateEntry(follow, it) } }
        .sortedWith(compareByDescending<UpdateEntry> { sourceDate(it.chapter.published) ?: Instant.ofEpochMilli(it.chapter.foundAt) })
    val days = entries.groupBy { it.day }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ChekTopBar("Following", scrollBehavior, actions = {
                if (entries.isNotEmpty()) {
                    IconButton(onClick = { app.follows.markAllSeen() }) { Icon(Icons.Outlined.DoneAll, "Mark All as Seen") }
                }
            })
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (follows.isEmpty()) {
                EmptyState(
                    title = "No Series Followed",
                    message = "Series you follow appear here, with their new chapters.",
                    icon = Icons.Outlined.Notifications,
                )
                return@Box
            }
            RefreshBox(
                isRefreshing = isChecking,
                onRefresh = { scope.launch { app.follows.checkForNewChapters(force = true) } },
            ) {
                LazyColumn(Modifier.readableWidth().fillMaxSize()) {
                    if (entries.isEmpty()) {
                        item {
                            Text(
                                if (isChecking) "Checking for new chapters…" else "No new chapters. Pull down to check now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                // Lined up with the section headers and the rows' text below.
                                modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 8.dp),
                            )
                        }
                    }
                    days.forEach { (day, dayEntries) ->
                        header(dayTitle(day))
                        itemsIndexed(dayEntries, key = { _, it -> it.follow.key + "/" + it.chapter.id }) { index, entry ->
                            val client = remember(entry.follow.serverId) { app.servers.client(entry.follow.serverId) }
                            ListItem(
                                colors = groupedItemColors(),
                                modifier = Modifier.groupedRow(index, dayEntries.size).clickable {
                                    // Opening it is seeing it.
                                    app.follows.markSeen(entry.follow.key, entry.chapter.id)
                                    val follow = entry.follow
                                    val ref = chapterRef(
                                        follow.serverId, follow.source, follow.seriesId, follow.title, follow.isRightToLeft, follow.coverPath,
                                        SourceChapter(id = entry.chapter.id, title = entry.chapter.title),
                                    ).copy(chapterTitle = entry.chapter.title)
                                    router.open(app.readingItem(ref))
                                },
                                leadingContent = {
                                    Cover(
                                        model = entry.follow.coverPath?.let { client?.sourceImageUrl(it) },
                                        title = entry.follow.title,
                                        client = client,
                                        modifier = Modifier.width(44.dp),
                                    )
                                },
                                headlineContent = { Text(entry.chapter.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(entry.follow.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                    header("Series")
                    val sorted = follows.sortedByDescending { it.followedAt }
                    itemsIndexed(sorted, key = { _, it -> "series/" + it.key }) { index, follow ->
                        FollowedRow(follow, Modifier.groupedRow(index, sorted.size))
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FollowedRow(follow: FollowedSeries, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val client = remember(follow.serverId) { app.servers.client(follow.serverId) }
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box {
        ListItem(
            colors = groupedItemColors(),
            modifier = modifier.combinedClickable(
                onClick = { router.push(Routes.SourceSeries(follow.serverId, follow.source, follow.seriesId, follow.title)) },
                onLongClickLabel = "More",
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
            ),
            leadingContent = {
                Cover(follow.coverPath?.let { client?.sourceImageUrl(it) }, follow.title, Modifier.width(44.dp), client)
            },
            headlineContent = { Text(follow.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                val count = follow.unseen.size
                Text(
                    when (count) {
                        0 -> app.servers.account(follow.serverId)?.name ?: ""
                        1 -> "1 new chapter"
                        else -> "$count new chapters"
                    },
                    color = if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Unfollow") },
                leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null) },
                onClick = { menu = false; app.follows.unfollow(follow.key) },
            )
        }
    }
}

private fun dayTitle(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
}

/**
 * A shelf of the series you follow for Home, newest followed first, each
 * with how many new chapters it has. Shows nothing when you follow none.
 * Its header opens [UpdatesScreen].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FollowingShelf(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val follows by app.follows.follows.collectAsState()
    LaunchedEffect(Unit) { app.follows.checkForNewChapters() }
    // A tapped new-chapters notification opens Updates, from Home where the app starts.
    val open by app.openRequests.pending.collectAsState()
    LaunchedEffect(open) {
        if (open == OPEN_UPDATES) {
            app.openRequests.take()
            router.push(Routes.Updates)
        }
    }
    if (follows.isEmpty()) return
    val haptics = LocalHapticFeedback.current
    // Laid out like Home's other shelves: the same margins, cover width and title arrow.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { router.push(Routes.Updates) }.padding(horizontal = Metrics.margin, vertical = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text("Following", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Series with something new come first, then the newest followed.
        val sorted = follows.sortedWith(compareByDescending<FollowedSeries> { it.unseen.size }.thenByDescending { it.followedAt })
        LazyRow(contentPadding = PaddingValues(horizontal = Metrics.margin), horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing)) {
            items(sorted, key = { it.key }) { follow ->
                val client = remember(follow.serverId) { app.servers.client(follow.serverId) }
                var menu by remember { mutableStateOf(false) }
                val unseen = follow.unseen.size
                Box {
                    Column(
                        Modifier.width(Metrics.shelfCoverWidth).clip(MaterialTheme.shapes.small).combinedClickable(
                            onClick = { router.push(Routes.SourceSeries(follow.serverId, follow.source, follow.seriesId, follow.title)) },
                            onLongClickLabel = "More",
                            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                        ),
                        verticalArrangement = Arrangement.spacedBy(Metrics.captionSpacing),
                    ) {
                        Cover(follow.coverPath?.let { client?.sourceImageUrl(it) }, follow.title, Modifier.fillMaxWidth(), client)
                        Text(follow.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                unseen == 1 -> "1 new chapter"
                                unseen > 1 -> "$unseen new chapters"
                                follow.chapterCount == 1 -> "1 chapter"
                                else -> "${follow.chapterCount} chapters"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (unseen > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Unfollow") },
                            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null) },
                            onClick = { menu = false; app.follows.unfollow(follow.key) },
                        )
                    }
                }
            }
        }
    }
}
