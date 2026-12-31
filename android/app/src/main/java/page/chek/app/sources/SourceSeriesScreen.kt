@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.sources

import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import page.chek.app.shared.readableWidth

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChapterOrder
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.SourceSeries
import page.chek.app.data.api.asChekError
import page.chek.app.data.api.setReleaseGroup
import page.chek.app.data.api.sourceChapterPage
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.data.api.sourceSeries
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
import page.chek.app.ui.components.LoadState
import page.chek.app.ui.components.LoadingState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import page.chek.app.ui.theme.filledButtonColors

/** Owns a site's series on screen: its details and its chapters a page at a time. */
@Stable
class SourceSeriesModel(private val app: AppContainer, val account: String, val source: String, val seriesId: String) {
    var series by mutableStateOf<LoadState<SourceSeries>>(LoadState.Loading)
        private set
    var chapters by mutableStateOf(emptyList<SourceChapter>())
        private set
    var phase by mutableStateOf<PagePhase>(PagePhase.Loading)
        private set
    var order by mutableStateOf(
        if (prefs(app).getBoolean("newestFirst", true)) ChapterOrder.NewestFirst else ChapterOrder.OldestFirst
    )
        private set
    var total by mutableStateOf<Int?>(null)
        private set
    var chapterCount by mutableStateOf<Int?>(null)
        private set
    var preferredGroup by mutableStateOf<String?>(null)
        private set
    /** The first chapter in reading order, for Start Reading when the list opens newest first. */
    var firstChapter by mutableStateOf<SourceChapter?>(null)
        private set
    private var nextOffset: Int? = 0
    /** Where the loaded chapters start, counted in releases from the end [order] names; past 0 after a jump. */
    var start by mutableStateOf(0)
        private set
    /** Whether what's showing came from [SeriesCache] and the site hasn't answered yet. */
    private var isCached by mutableStateOf(false)

    suspend fun load(refresh: Boolean = false) = coroutineScope {
        if (series !is LoadState.Loaded && chapters.isEmpty()) showCached()
        val details = async { loadSeries() }
        val formats = async { app.learnFormats(account, source) }
        // Pulling to refresh after a jump reads the run you're in again, as on iOS, rather than going back to the top.
        loadChapters(refresh, at = if (refresh) start else 0)
        details.await()
        formats.await()
        saveSnapshot()
    }

    /** What the site said last time shows at once, rather than nothing until it answers. */
    private suspend fun showCached() {
        val snapshot = SeriesCache.read(app.context, account, source, seriesId) ?: return
        series = LoadState.Loaded(snapshot.series)
        if (snapshot.order == order && snapshot.chapters.isNotEmpty()) {
            chapters = snapshot.chapters
            total = snapshot.total
            chapterCount = snapshot.chapterCount
            phase = PagePhase.Complete
            isCached = true
        }
    }

    private suspend fun saveSnapshot() {
        val loaded = (series as? LoadState.Loaded)?.value ?: return
        // A run from the middle would open next time as if it were the top of the list.
        if (isCached || start > 0) return
        SeriesCache.write(
            app.context, account, source,
            SeriesCache.Snapshot(series = loaded, order = order, chapters = chapters.take(200), total = total, chapterCount = chapterCount),
        )
    }

    private suspend fun loadSeries() {
        try {
            series = LoadState.Loaded(app.servers.withSession(account) { it.sourceSeries(source, seriesId) })
        } catch (e: Exception) {
            if (series !is LoadState.Loaded) series = LoadState.Failed(e.asChekError())
        }
    }

    // Bumped by every fresh start (refresh, new order, new group), so a page asked for before it is dropped.
    private var generation = 0

    suspend fun loadChapters(refresh: Boolean = false, at: Int = 0) {
        generation++
        if (at == 0) jumpedTo = null
        readingOrder = null
        if (chapters.isEmpty()) phase = PagePhase.Loading
        nextOffset = at
        page(replace = true, refresh = refresh)
        if (order == ChapterOrder.NewestFirst && firstChapter == null && nextOffset != null) {
            firstChapter = runCatching {
                app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, ChapterOrder.OldestFirst, limit = 1) }.items.firstOrNull()
            }.getOrNull()
        }
    }

    suspend fun loadMore() {
        if (phase != PagePhase.Idle) return
        phase = PagePhase.LoadingMore
        page(replace = false, refresh = false)
    }

    private suspend fun page(replace: Boolean, refresh: Boolean) {
        val offset = nextOffset ?: run { phase = PagePhase.Complete; return }
        val asked = generation
        try {
            val page = app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, order, offset, 100, refresh) }
            if (asked != generation) return
            // Pages guessed by count can overlap, and a repeated id would crash the list.
            chapters = (if (replace) page.items else chapters + page.items).distinctBy { it.id }
            if (replace) start = offset
            isCached = false
            total = page.total
            chapterCount = page.chapterCount
            preferredGroup = page.preferredGroup
            // An older server pages by count.
            nextOffset = page.nextOffset ?: (offset + page.items.size).takeIf { it < page.total && page.items.isNotEmpty() }
            if (nextOffset?.let { it <= offset } == true) nextOffset = null
            phase = if (nextOffset == null) PagePhase.Complete else PagePhase.Idle
            if (order == ChapterOrder.OldestFirst && replace && offset == 0) firstChapter = page.items.firstOrNull()
            if (order == ChapterOrder.NewestFirst && nextOffset == null) firstChapter = chapters.lastOrNull()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (asked != generation) return
            phase = when {
                // The chapters seen last time stay when the site can't be reached.
                replace && isCached -> PagePhase.Complete.also { nextOffset = null }
                replace -> PagePhase.Failed(e.asChekError())
                else -> PagePhase.Idle.also { nextOffset = null }
            }
        }
    }

    /** The series in runs of a page, for Go to Chapters. See [chapterRanges]. Not while only the cache has answered, as on iOS offline, since a jump needs the site. */
    val ranges: List<IntRange> get() = if (isCached) emptyList() else chapterRanges(total, chapterCount)

    /** Counts jumps, so the list can scroll to the run each one shows. */
    var jumps by mutableStateOf(0)
        private set

    /** The run last jumped to, so trying again after a failure asks for the same one. */
    private var jumpedTo: IntRange? = null

    /**
     * Shows the run of chapters [range] covers in reading order, in the
     * order shown. The list empties to a loading row under the header at
     * once, so the tap answers even while the site is slow.
     */
    suspend fun jump(range: IntRange) {
        val total = total ?: return
        generation++
        jumpedTo = range
        chapters = emptyList()
        phase = PagePhase.Loading
        jumps++
        nextOffset = rangeOffset(range, total, order)
        val asked = generation
        page(replace = true, refresh = false)
        if (asked == generation && chapters.isNotEmpty()) landings++
    }

    /** Counts jumps whose run has arrived: the list scrolls again then, since a loading row is too short to scroll the header to the top. */
    var landings by mutableStateOf(0)
        private set

    /** Asks again for what failed: the run jumped to, or the first page. */
    suspend fun retry() {
        val range = jumpedTo
        if (range != null && total != null) jump(range) else loadChapters()
    }

    /** Adds the page before the loaded ones, after a jump into the middle. */
    suspend fun loadEarlier() {
        if (phase != PagePhase.Idle && phase != PagePhase.Complete || start <= 0) return
        val asked = generation
        val before = phase
        val offset = maxOf(0, start - 100)
        phase = PagePhase.LoadingMore
        try {
            val page = app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, order, offset, start - offset) }
            if (asked != generation) return
            // A page from an earlier offset can run into the loaded ones, since it counts chapters and offsets count releases.
            val seen = chapters.map { it.id }.toSet()
            chapters = page.items.filter { it.id !in seen } + chapters
            start = offset
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
        if (asked == generation) phase = before
    }

    suspend fun setOrder(new: ChapterOrder) {
        if (new == order) return
        order = new
        // The order you last chose is the one the next series opens in.
        prefs(app).edit().putBoolean("newestFirst", new == ChapterOrder.NewestFirst).apply()
        chapters = emptyList()
        loadChapters()
    }

    /** Every chapter in reading order, read once a screen and kept, for finding where you are. */
    private var readingOrder: List<SourceChapter>? = null

    /**
     * The chapter you opened last, or the one after it once it's finished,
     * or else the first, with its status. When every chapter is loaded
     * they're enough; otherwise the place you left off can sit outside the
     * pages shown (after a jump, or newest first in a long series), so the
     * whole list is read once, 500 at a time.
     */
    suspend fun nextToRead(previous: Pair<SourceChapter, ReadingStatus>?): Pair<SourceChapter, ReadingStatus>? {
        val positions = app.progress.positions.value
        val prefix = PublicationRef.Source(account, source, "").storageKey
        // What the cache showed is only the first 200, so it can't stand for every chapter.
        val everyLoaded = start == 0 && phase == PagePhase.Complete && !isCached
        val inOrder = if (everyLoaded || positions.keys.none { it.startsWith(prefix) }) {
            if (order == ChapterOrder.OldestFirst) chapters else chapters.reversed()
        } else {
            // Unreachable, what the button said stays rather than falling back to Start Reading.
            readingOrder ?: fullReadingOrder()?.also { readingOrder = it } ?: previous?.let { return it }
                ?: (if (order == ChapterOrder.OldestFirst) chapters else chapters.reversed())
        }
        fun position(c: SourceChapter) =
            c.allReleases.mapNotNull { positions[PublicationRef.Source(account, source, it.id).storageKey] }.maxByOrNull { it.updatedAt }
        val latest = inOrder.withIndex().mapNotNull { (i, c) -> position(c)?.let { Triple(i, c, it) } }.maxByOrNull { it.third.updatedAt }
        if (latest != null) {
            val status = ReadingStatus.of(latest.third)
            if (status != ReadingStatus.Finished) return latest.second to status
            val following = inOrder.getOrNull(latest.first + 1)
            return if (following != null) following to app.status(account, source, following) else latest.second to status
        }
        return (firstChapter ?: inOrder.firstOrNull())?.let { it to ReadingStatus.New }
    }

    private suspend fun fullReadingOrder(): List<SourceChapter>? {
        val all = mutableListOf<SourceChapter>()
        var offset: Int? = 0
        var pages = 0
        return try {
            while (pages < 40) {
                val current = offset ?: break
                val page = app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, ChapterOrder.OldestFirst, current, 500) }
                pages++
                all += page.items
                val next = page.nextOffset ?: (current + page.items.size).takeIf { it < page.total && page.items.isNotEmpty() }
                offset = next?.takeIf { it > current }
            }
            all.distinctBy { it.id }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    suspend fun prefer(group: String?) {
        runCatching { app.servers.withSession(account) { it.setReleaseGroup(source, seriesId, group) } }
        loadChapters()
    }

    fun isFirst(chapter: SourceChapter): Boolean =
        firstChapter?.id == chapter.id || (order == ChapterOrder.OldestFirst && chapters.firstOrNull()?.id == chapter.id)

    /**
     * Every chapter before [chapter] in reading order, asked of the site
     * oldest first, since the ones before it may not be loaded yet. Falls
     * back to the loaded ones when the site can't be reached.
     */
    /** Every chapter in reading order, asked of the site; null when it can't be reached. */
    suspend fun allChapters(): List<SourceChapter>? {
        val all = mutableListOf<SourceChapter>()
        var offset: Int? = 0
        var pages = 0
        return try {
            while (pages < 100) {
                val current = offset ?: break
                val page = app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, ChapterOrder.OldestFirst, current, 100) }
                pages++
                all += page.items
                val next = page.nextOffset ?: (current + page.items.size).takeIf { it < page.total && page.items.isNotEmpty() }
                offset = next?.takeIf { it > current }
            }
            all
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Unread chapters not yet downloaded, in reading order, after the last
     * one you opened; the first [limit] of them, or all.
     */
    suspend fun toDownload(limit: Int?): List<SourceChapter>? {
        val all = allChapters() ?: return null
        val positions = app.progress.positions.value
        fun opened(c: SourceChapter) = c.allReleases.mapNotNull { positions[PublicationRef.Source(account, source, it.id).storageKey] }.maxOfOrNull { it.updatedAt }
        val last = all.withIndex().mapNotNull { (i, c) -> opened(c)?.let { i to it } }.maxByOrNull { it.second }?.first
        val after = if (last == null) all else all.drop(last + 1)
        val wanted = after.filter {
            app.status(account, source, it) != ReadingStatus.Finished &&
                app.chapterDownloads.state(account, source, it.id) == DownloadState.None
        }
        return if (limit == null) wanted else wanted.take(limit)
    }

    suspend fun chaptersBefore(chapter: SourceChapter): List<SourceChapter> {
        val ids = chapter.allReleases.map { it.id }.toSet()
        val earlier = mutableListOf<SourceChapter>()
        var offset: Int? = 0
        var pages = 0
        try {
            while (pages < 100) {
                val current = offset ?: break
                val page = app.servers.withSession(account) { it.sourceChapterPage(source, seriesId, ChapterOrder.OldestFirst, current, 100) }
                pages++
                for (item in page.items) {
                    if (item.allReleases.any { it.id in ids }) return earlier
                    earlier += item
                }
                val next = page.nextOffset ?: (current + page.items.size).takeIf { it < page.total && page.items.isNotEmpty() }
                offset = next?.takeIf { it > current }
            }
        } catch (_: Exception) {
        }
        // Not found or not reached: only what's loaded is known.
        val index = chapters.indexOfFirst { it.id == chapter.id }
        if (index < 0) return emptyList()
        return if (order == ChapterOrder.NewestFirst) chapters.drop(index + 1) else chapters.take(index)
    }

    /** Release groups seen in the loaded chapters, for the picker. */
    val groups: List<String>
        get() = chapters.flatMap { c -> c.allReleases.mapNotNull { it.releaseGroup } }.distinct().sorted()

    companion object {
        private fun prefs(app: AppContainer) = app.context.getSharedPreferences("sourceSeries", android.content.Context.MODE_PRIVATE)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceSeriesScreen(route: Routes.SourceSeries) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val model = remember(route.accountId, route.source, route.seriesId) {
        SourceSeriesModel(app, route.accountId, route.source, route.seriesId)
    }
    val client = remember(route.accountId) { app.servers.client(route.accountId) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(model) { model.load() }

    val loadedSeries = (model.series as? LoadState.Loaded)?.value
    // Opening the series is seeing its chapters: none are new now.
    LaunchedEffect(loadedSeries, model.total) {
        val total = model.total
        if (loadedSeries != null && total != null) app.follows.didOpen(route.accountId, route.source, loadedSeries, total)
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { ChekTopBar(route.title, scrollBehavior) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val state = model.series
            when {
                // The chapters can come first: they show under what's known of the series.
                state is LoadState.Failed && model.chapters.isEmpty() ->
                    ErrorState(state.error, onRetry = { scope.launch { model.load() } })
                state is LoadState.Loading && model.chapters.isEmpty() -> LoadingState()
                else -> RefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { scope.launch { refreshing = true; model.load(refresh = true); refreshing = false } },
                ) {
                    SeriesContent(
                        model = model,
                        series = loadedSeries ?: SourceSeries(id = route.seriesId, title = route.title),
                        client = client,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeriesContent(model: SourceSeriesModel, series: SourceSeries, client: ChekClient?) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val positions by app.progress.positions.collectAsState()
    val follows by app.follows.follows.collectAsState()
    val downloads by app.chapterDownloads.states.collectAsState()
    val follow = follows.firstOrNull { it.key == page.chek.app.sources.FollowedSeries.key(model.account, model.source, series.id) }
    val unseen = follow?.unseen.orEmpty().map { it.id }.toSet()
    // Worked out off the list, since it may read every chapter once to find where you are.
    var next by remember { mutableStateOf<Pair<SourceChapter, ReadingStatus>?>(null) }
    LaunchedEffect(positions, model.chapters, model.firstChapter, model.phase) {
        // A page still arriving can't say yet whether everything is loaded.
        if (model.phase != PagePhase.Loading && model.phase != PagePhase.LoadingMore) next = model.nextToRead(previous = next)
    }
    // The answer doesn't change anything here: the check runs either way and notifies only if allowed.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun open(chapter: SourceChapter) {
        router.open(app.readingItem(chapterRef(model.account, model.source, series, chapter)))
    }

    val haptics = LocalHapticFeedback.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // A jump shows its run from the chapters header, wherever the list was scrolled.
    LaunchedEffect(model.jumps, model.landings) { if (model.jumps > 0) listState.animateScrollToItem(1) }
    LazyColumn(Modifier.readableWidth().fillMaxSize(), state = listState) {
        item(key = "header") {
            SeriesHeader(
                series = series,
                count = model.chapterCount ?: model.total?.takeIf { model.chapters.none { it.releases != null } },
                client = client,
                next = next,
                isFollowing = follow != null,
                // Following counts what's there now, so it waits for the chapter count.
                canFollow = follow != null || model.total != null,
                onRead = { next?.let { open(it.first) } },
                onFollow = {
                    haptics.performHapticFeedback(if (follow == null) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    if (follow != null) app.follows.unfollow(follow.key)
                    else if (app.follows.follow(series, model.total ?: 0, model.account, model.source) &&
                        FollowNotifications.needsPermission(app.context)
                    ) {
                        // Asked the first time you follow a series, which is when notifications first mean something.
                        askToNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            )
        }
        if ((model.total ?: 0) > 1) {
            item(key = "chapters-header") { ChaptersHeader(model, series, scope) }
        }
        when (val phase = model.phase) {
            // Rows the shape of chapters, as on iOS, so the list keeps its height while a page or a jump loads.
            PagePhase.Loading -> items(8, key = { "placeholder-$it" }) { PlaceholderChapterRow(it) }
            is PagePhase.Failed -> item {
                Box(Modifier.fillMaxWidth().height(320.dp)) {
                    ErrorState(phase.error, onRetry = { scope.launch { model.retry() } })
                }
            }
            else -> if (model.chapters.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().height(280.dp)) {
                        EmptyState(
                            title = "No Chapters",
                            message = "This site doesn't have chapters for this series. Licensed series are often available only from their publisher.",
                            icon = Icons.Outlined.LibraryBooks,
                        )
                    }
                }
            } else {
                // After a jump into the middle, the chapters before it are a tap away.
                if (model.start > 0) item(key = "earlier") { EarlierChaptersRow(model, scope) }
                itemsIndexed(model.chapters, key = { _, c -> c.id }) { index, chapter ->
                    if (index >= model.chapters.size - 10) {
                        LaunchedEffect(model.chapters.size) { model.loadMore() }
                    }
                    val ref = chapterRef(model.account, model.source, series, chapter)
                    ChapterRow(
                        chapter = chapter,
                        download = downloads[app.chapterDownloads.key(model.account, model.source, chapter.id)] ?: DownloadState.None,
                        canDownload = app.sourceFormats.canDownload(model.source, model.account),
                        onDownload = { app.chapterDownloads.download(ref) },
                        onRemoveDownload = { app.chapterDownloads.remove(ref) },
                        status = app.status(model.account, model.source, chapter),
                        isNew = chapter.id in unseen,
                        authors = series.contributors.map { it.name.lowercase() }.toSet(),
                        onOpen = { open(chapter) },
                        onPick = { release -> open(chapter.picking(release)) },
                        onMarkFinished = { app.markFinished(model.account, model.source, chapter) },
                        onMarkUnread = { app.markUnread(model.account, model.source, chapter) },
                        onMarkPrevious = if (model.isFirst(chapter)) null else ({
                            scope.launch {
                                model.chaptersBefore(chapter)
                                    .filter { app.status(model.account, model.source, it) != ReadingStatus.Finished }
                                    .forEach { app.markFinished(model.account, model.source, it) }
                            }
                        }),
                    )
                }
                if (model.phase == PagePhase.LoadingMore) {
                    item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                }
            }
        }
    }
}

@Composable
private fun SeriesHeader(
    series: SourceSeries,
    count: Int?,
    client: ChekClient?,
    next: Pair<SourceChapter, ReadingStatus>?,
    isFollowing: Boolean,
    canFollow: Boolean,
    onRead: () -> Unit,
    onFollow: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Cover(
                model = series.coverUrl?.let { client?.sourceImageUrl(it) },
                title = series.title,
                client = client,
                modifier = Modifier.width(120.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(series.title, style = MaterialTheme.typography.headlineSmall)
                val authors = series.contributors.map { it.name }.distinct()
                if (authors.isNotEmpty()) {
                    Text(authors.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val meta = details(series, count)
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // Reading and following as one connected button group, as Pixel apps pair a main action with a toggle.
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onRead,
                colors = filledButtonColors(),
                enabled = next != null,
                shapes = ButtonShapes(ButtonGroupDefaults.connectedLeadingButtonShape, ButtonGroupDefaults.connectedLeadingButtonPressShape),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(readLabel(next), maxLines = 1)
            }
            FilledTonalToggleButton(
                checked = isFollowing,
                onCheckedChange = { onFollow() },
                enabled = canFollow,
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(if (isFollowing) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isFollowing) "Following" else "Follow")
            }
        }
        series.summary?.takeIf { it.isNotBlank() }?.let { summary ->
            Text(
                summary.trim(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.animateContentSize().clickable(onClickLabel = if (expanded) "show less" else "show more") { expanded = !expanded },
            )
        }
        series.tags?.takeIf { it.isNotEmpty() }?.let { tags ->
            Text(tags.take(8).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun readLabel(next: Pair<SourceChapter, ReadingStatus>?): String {
    val (chapter, status) = next ?: return "Start Reading"
    if (status == ReadingStatus.New) return "Start Reading"
    val title = chapter.number?.let { "Chapter $it" } ?: chapter.displayTitle
    return if (title.length <= 14) "Continue $title" else "Continue Reading"
}

private fun details(series: SourceSeries, count: Int?): String {
    val parts = mutableListOf<String>()
    when {
        count == 1 -> parts += "1 chapter"
        count != null && count > 1 -> parts += "$count chapters"
    }
    when (series.status) {
        "ongoing" -> parts += "Ongoing"
        "completed" -> parts += "Completed"
        "hiatus" -> parts += "On Hiatus"
        "cancelled" -> parts += "Canceled"
    }
    series.year?.let { parts += it.toString() }
    when (series.contentRating) {
        "suggestive" -> parts += "Suggestive"
        "erotica" -> parts += "Erotica"
        "pornographic" -> parts += "Pornographic"
    }
    return parts.joinToString(" · ")
}

/**
 * [scope] is the screen's, not the row's: the header is a lazy item and
 * leaves composition when scrolled away, which would cancel an order
 * change or jump halfway and leave the list loading.
 */
@Composable
private fun ChaptersHeader(model: SourceSeriesModel, series: SourceSeries, scope: kotlinx.coroutines.CoroutineScope) {
    val app = LocalApp.current
    val downloads by app.chapterDownloads.states.collectAsState()
    var downloadMenu by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf<DownloadPhase>(DownloadPhase.Idle) }
    fun start(chapters: List<SourceChapter>) = chapters.forEach { app.chapterDownloads.download(chapterRef(model.account, model.source, series, it)) }
    fun find(limit: Int?) {
        finding = DownloadPhase.Finding
        scope.launch {
            val found = model.toDownload(limit)
            finding = when {
                found == null -> DownloadPhase.Failed
                limit == null && found.size > 5 -> DownloadPhase.Confirming(found)
                else -> DownloadPhase.Idle.also { start(found) }
            }
        }
    }
    var orderMenu by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    var goingTo by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Chapters", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (app.sourceFormats.canDownload(model.source, model.account)) Box {
            if (finding == DownloadPhase.Finding) {
                LoadingIndicator(Modifier.padding(8.dp).size(32.dp))
            } else {
                IconButton(onClick = { downloadMenu = true }) { Icon(Icons.Outlined.Download, "Downloads") }
            }
            val kept = model.chapters.filter { downloads[app.chapterDownloads.key(model.account, model.source, it.id)] == DownloadState.Downloaded }
            DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                DropdownMenuItem(text = { Text("Download Next 5 Unread") }, leadingIcon = { Icon(Icons.Outlined.Download, null) }, onClick = { downloadMenu = false; find(5) })
                DropdownMenuItem(text = { Text("Download All Unread") }, leadingIcon = { Icon(Icons.Outlined.DownloadForOffline, null) }, onClick = { downloadMenu = false; find(null) })
                if (kept.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(if (kept.size == 1) "Remove 1 Download" else "Remove ${kept.size} Downloads", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            downloadMenu = false
                            kept.forEach { app.chapterDownloads.remove(chapterRef(model.account, model.source, series, it)) }
                        },
                    )
                }
            }
        }
        val groups = model.groups
        if (groups.size > 1) {
            Box {
                IconButton(onClick = { groupMenu = true }) { Icon(Icons.Outlined.Groups, "Release Group") }
                DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Default Release") },
                        trailingIcon = { if (model.preferredGroup == null) Icon(Icons.Outlined.CheckCircle, null) },
                        onClick = { groupMenu = false; scope.launch { model.prefer(null) } },
                    )
                    groups.forEach { group ->
                        DropdownMenuItem(
                            text = { Text(group) },
                            trailingIcon = { if (model.preferredGroup.equals(group, ignoreCase = true)) Icon(Icons.Outlined.CheckCircle, null) },
                            onClick = { groupMenu = false; scope.launch { model.prefer(group) } },
                        )
                    }
                }
            }
        }
        Box {
            TextButton(onClick = { orderMenu = true }) {
                Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (model.order == ChapterOrder.NewestFirst) "Newest First" else "Oldest First")
            }
            DropdownMenu(expanded = orderMenu, onDismissRequest = { orderMenu = false }) {
                listOf(ChapterOrder.NewestFirst to "Newest First", ChapterOrder.OldestFirst to "Oldest First").forEach { (order, label) ->
                    // A leading tick, with room kept on the other row, so both line up with Go to Chapters below.
                    DropdownMenuItem(
                        text = { Text(label) },
                        leadingIcon = {
                            if (model.order == order) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                            else Spacer(Modifier.size(24.dp))
                        },
                        modifier = Modifier.semantics { selected = model.order == order },
                        onClick = {
                            orderMenu = false
                            if (model.order != order) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            scope.launch { model.setOrder(order) }
                        },
                    )
                }
                // Long series in runs of a page, as on iOS, under the order they follow.
                if (model.ranges.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    DropdownMenuItem(
                        text = { Text("Go to Chapters") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ArrowForward, null) },
                        onClick = { orderMenu = false; goingTo = true },
                    )
                }
            }
        }
    }
    if (goingTo) GoToChaptersSheet(model, scope, onDismiss = { goingTo = false })
    when (val phase = finding) {
        is DownloadPhase.Confirming -> AlertDialog(
            onDismissRequest = { finding = DownloadPhase.Idle },
            title = { Text("Download ${phase.chapters.size} Chapters?") },
            text = { Text("They download one at a time while Chek is open and stay on this device until you remove them.") },
            confirmButton = { TextButton(onClick = { finding = DownloadPhase.Idle; start(phase.chapters) }) { Text("Download All") } },
            dismissButton = { TextButton(onClick = { finding = DownloadPhase.Idle }) { Text("Cancel") } },
        )
        DownloadPhase.Failed -> AlertDialog(
            onDismissRequest = { finding = DownloadPhase.Idle },
            title = { Text("Couldn't Load Chapters") },
            text = { Text("Check your connection and try again.") },
            confirmButton = { TextButton(onClick = { finding = DownloadPhase.Idle }) { Text("OK") } },
        )
        else -> {}
    }
}

private sealed interface DownloadPhase {
    data object Idle : DownloadPhase
    data object Finding : DownloadPhase
    data class Confirming(val chapters: List<SourceChapter>) : DownloadPhase
    data object Failed : DownloadPhase
}

private val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())

/** A chapter row still on its way: a title and a date line in a quiet tone, gently pulsing. */
@Composable
private fun PlaceholderChapterRow(index: Int) {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "placeholder")
    val alpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.5f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween<Float>(900),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "alpha",
    )
    val tone = MaterialTheme.colorScheme.surfaceContainerHighest
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
    ListItem(
        headlineContent = {
            Box(Modifier.padding(vertical = 4.dp).width(if (index % 3 == 1) 168.dp else 132.dp).height(16.dp).graphicsLayer { this.alpha = alpha }.background(tone, shape))
        },
        supportingContent = {
            Box(Modifier.padding(vertical = 4.dp).width(112.dp).height(12.dp).graphicsLayer { this.alpha = alpha }.background(tone, shape))
        },
        modifier = if (index == 0) Modifier.semantics { contentDescription = "Loading chapters" } else Modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: SourceChapter,
    download: DownloadState,
    canDownload: Boolean,
    onDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    status: ReadingStatus,
    isNew: Boolean,
    authors: Set<String>,
    onOpen: () -> Unit,
    onPick: (page.chek.app.data.api.SourceRelease) -> Unit,
    onMarkFinished: () -> Unit,
    onMarkUnread: () -> Unit,
    onMarkPrevious: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val finished = status == ReadingStatus.Finished
    val group = chapter.releaseGroup?.takeIf { it.lowercase() !in authors }
    val supporting = listOfNotNull(
        chapter.publishedAt?.let { dayFormat.format(it) },
        group,
        if (chapter.official == true) "Official" else null,
        (chapter.releases?.size ?: 1).takeIf { it > 1 }?.let { "$it releases" },
        (status as? ReadingStatus.InProgress)?.let { "${(it.fraction * 100).toInt()}%" },
    ).joinToString(" · ")
    Box {
        ListItem(
            modifier = Modifier.combinedClickable(
                onClick = onOpen,
                onLongClickLabel = "More",
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
            ),
            headlineContent = {
                // The new dot sits beside the title, so new and seen rows keep one edge.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isNew) {
                        Box(
                            Modifier.padding(end = 8.dp).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                                .semantics { contentDescription = "New" },
                        )
                    }
                    Text(
                        chapter.displayTitle,
                        color = if (finished) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            supportingContent = if (supporting.isNotEmpty()) ({ Text(supporting, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (download) {
                        is DownloadState.Downloading -> CircularWavyProgressIndicator(
                            progress = { download.fraction },
                            modifier = Modifier.size(24.dp),
                        )
                        DownloadState.Downloaded -> Icon(Icons.Outlined.DownloadDone, "Downloaded", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        is DownloadState.Failed -> Icon(Icons.Outlined.ErrorOutline, "Couldn't Download", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                        DownloadState.None -> {}
                    }
                    // One size for every status glyph, so a row's icons line up.
                    if (finished) Icon(Icons.Outlined.CheckCircle, "Finished", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            // Downloading first, set apart, then reading state, in iOS's order.
            // A book site's chapters are kept once opened, so they offer no download.
            if (canDownload || download != DownloadState.None) when (download) {
                DownloadState.Downloaded -> DropdownMenuItem(text = { Text("Remove Download") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) }, onClick = { menu = false; onRemoveDownload() })
                is DownloadState.Downloading -> DropdownMenuItem(text = { Text("Cancel Download") }, leadingIcon = { Icon(Icons.Outlined.Close, null) }, onClick = { menu = false; onRemoveDownload() })
                else -> DropdownMenuItem(text = { Text("Download") }, leadingIcon = { Icon(Icons.Outlined.Download, null) }, onClick = { menu = false; onDownload() })
            }
            if (canDownload || download != DownloadState.None) HorizontalDivider()
            if (finished) {
                DropdownMenuItem(text = { Text("Mark as Unread") }, leadingIcon = { Icon(Icons.Outlined.RadioButtonUnchecked, null) }, onClick = { menu = false; onMarkUnread() })
            } else {
                DropdownMenuItem(text = { Text("Mark as Finished") }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) }, onClick = { menu = false; onMarkFinished() })
            }
            if (onMarkPrevious != null) {
                DropdownMenuItem(text = { Text("Mark Previous as Finished") }, leadingIcon = { Icon(Icons.Outlined.DoneAll, null) }, onClick = { menu = false; onMarkPrevious() })
            }
            val releases = chapter.releases.orEmpty()
            if (releases.size > 1) {
                releases.forEach { release ->
                    DropdownMenuItem(
                        text = { Text("Read from ${release.releaseGroup ?: "Unknown Group"}") },
                        leadingIcon = { Icon(Icons.Outlined.Groups, null) },
                        onClick = { menu = false; onPick(release) },
                    )
                }
            }
        }
    }
}
