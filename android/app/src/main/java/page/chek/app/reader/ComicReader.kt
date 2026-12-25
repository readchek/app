package page.chek.app.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.Locator

/** Reading on past the end: a pull this far past the last page opens what's next. */
private val leavePull = 96.dp

/** Whether a comic turns right to left, from its setting, then the file or site. */
fun ReaderSettings.isRightToLeft(fileSays: Boolean) = when (readingMode) {
    ReaderSettings.ReadingMode.Manga -> true
    ReaderSettings.ReadingMode.Automatic -> fileSays
    else -> false
}

/** A comic, one page at a time or as a strip, with what's next after the last page. */
@Composable
fun ComicReader(
    session: ReaderSession,
    comic: OpenedContent.Comic,
    settings: ReaderSettings,
    background: Color,
    foreground: Color,
    end: ChapterEnd?,
    onTap: () -> Unit,
    onOpenNext: () -> Unit,
    comments: ChapterEndComments? = null,
) {
    val count = comic.pages.size
    val startIndex = remember {
        if (session.item.startsAtEnd) count - 1 else ReaderSession.pageIndex(session.start, count) ?: 0
    }
    val report: (Int) -> Unit = { index ->
        if (index in 0 until count) {
            session.onLocation(
                ReaderLocation(
                    locator = ReaderSession.comicLocator(index, count),
                    progression = (index + 1).toDouble() / count,
                    position = index + 1,
                    count = count,
                    atEnd = index == count - 1,
                )
            )
        }
    }
    val isStrip = settings.readingMode == ReaderSettings.ReadingMode.Webtoon
    Box(Modifier.fillMaxSize().background(background)) {
        if (isStrip) {
            ComicStrip(session, comic, startIndex, end, foreground, report, onTap, onOpenNext, comments)
        } else {
            ComicPager(session, comic, startIndex, settings.isRightToLeft(comic.rightToLeft), end, foreground, report, onTap, onOpenNext, comments)
        }
    }
}

@Composable
private fun ComicPager(
    session: ReaderSession,
    comic: OpenedContent.Comic,
    startIndex: Int,
    rightToLeft: Boolean,
    end: ChapterEnd?,
    foreground: Color,
    report: (Int) -> Unit,
    onTap: () -> Unit,
    onOpenNext: () -> Unit,
    comments: ChapterEndComments?,
) {
    val app = LocalApp.current
    val count = comic.pages.size
    val hasEnd = end != null
    val pager = rememberPagerState(initialPage = startIndex) { count + if (hasEnd) 1 else 0 }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val currentReport by rememberUpdatedState(report)
    val openNext by rememberUpdatedState(onOpenNext)

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { currentReport(it) }
    }
    DisposableEffect(pager) {
        session.navigator = object : ReaderNavigator {
            override fun next() { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pager.pageCount - 1)) } }
            override fun previous() { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }
            override fun goToProgression(progression: Double) = goToPage((progression * (count - 1)).toInt())
            override fun goTo(locator: Locator) { ReaderSession.pageIndex(locator, count)?.let(::goToPage) }
            override fun goToPage(index: Int) { scope.launch { pager.scrollToPage(index.coerceIn(0, count - 1)) } }
        }
        onDispose { session.navigator = null }
    }

    val pull = with(LocalDensity.current) { leavePull.toPx() }
    val leaving = remember(pager, hasEnd) { LeaveConnection(pull, horizontal = true, reversed = rightToLeft) { pager.currentPage == pager.pageCount - 1 && hasEnd && end?.next != null } }
    leaving.onLeave = { openNext() }

    HorizontalPager(
        state = pager,
        reverseLayout = rightToLeft,
        userScrollEnabled = !zoomed,
        beyondViewportPageCount = 1,
        key = { it },
        modifier = Modifier.fillMaxSize().nestedScroll(leaving),
    ) { index ->
        if (index >= count) {
            ChapterEndPage(end!!, foreground, onOpenNext = { openNext() }, comments = comments, modifier = Modifier.pointerInput(Unit) { detectTapGestures { onTap() } })
        } else {
            ZoomablePage(
                onTap = { zone ->
                    // On a right-to-left page the start of the screen is the end of the turn.
                    when (zone) {
                        TapZone.Center -> onTap()
                        TapZone.Start -> if (rightToLeft) session.navigator?.next() else session.navigator?.previous()
                        TapZone.End -> if (rightToLeft) session.navigator?.previous() else session.navigator?.next()
                    }
                },
                onZoomedChange = { zoomed = it },
            ) {
                PageImage(comic.pages[index], app, Modifier.fillMaxSize(), ContentScale.Fit)
            }
        }
    }
}

@Composable
private fun ComicStrip(
    session: ReaderSession,
    comic: OpenedContent.Comic,
    startIndex: Int,
    end: ChapterEnd?,
    foreground: Color,
    report: (Int) -> Unit,
    onTap: () -> Unit,
    onOpenNext: () -> Unit,
    comments: ChapterEndComments?,
) {
    val app = LocalApp.current
    val count = comic.pages.size
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
    val scope = rememberCoroutineScope()
    val currentReport by rememberUpdatedState(report)
    val openNext by rememberUpdatedState(onOpenNext)

    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            // At the bottom the last page counts as read, even when it's short.
            if (!list.canScrollForward && info.totalItemsCount > 0) count - 1 else list.firstVisibleItemIndex
        }.collect { currentReport(it) }
    }
    DisposableEffect(list) {
        session.navigator = object : ReaderNavigator {
            override fun next() { scope.launch { list.animateScrollBy(list.layoutInfo.viewportSize.height * 0.85f) } }
            override fun previous() { scope.launch { list.animateScrollBy(-list.layoutInfo.viewportSize.height * 0.85f) } }
            override fun goToProgression(progression: Double) = goToPage((progression * (count - 1)).toInt())
            override fun goTo(locator: Locator) { ReaderSession.pageIndex(locator, count)?.let(::goToPage) }
            override fun goToPage(index: Int) { scope.launch { list.scrollToItem(index.coerceIn(0, count - 1)) } }
        }
        onDispose { session.navigator = null }
    }

    val pull = with(LocalDensity.current) { leavePull.toPx() }
    val leaving = remember(list) { LeaveConnection(pull, horizontal = false, reversed = false) { !list.canScrollForward && end?.next != null } }
    leaving.onLeave = { openNext() }

    LazyColumn(
        state = list,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(leaving)
            .pointerInput(Unit) { detectTapGestures { onTap() } },
    ) {
        itemsIndexed(comic.pages, key = { index, _ -> index }) { _, page ->
            PageImage(page, app, Modifier.fillMaxWidth(), ContentScale.FillWidth)
        }
        if (end != null) {
            item(key = "end") { ChapterEndPage(end, foreground, onOpenNext = { openNext() }, fill = false, comments = comments) }
        }
    }
}

@Composable
private fun PageImage(model: Any, app: page.chek.app.AppContainer, modifier: Modifier, scale: ContentScale) {
    var state by remember(model) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(
        modifier = if (state is AsyncImagePainter.State.Success) modifier else modifier.heightIn(min = 480.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            imageLoader = app.readerImages,
            contentScale = scale,
            onState = { state = it },
            modifier = if (scale == ContentScale.FillWidth) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
        )
        if (state is AsyncImagePainter.State.Loading) {
            CircularProgressIndicator(strokeWidth = 2.dp, color = Color.Gray.copy(alpha = 0.5f))
        }
    }
}

/**
 * Notices a reader pulling on past the end of what's scrollable, which
 * opens the next chapter, as turning past the last page does on iOS.
 */
private class LeaveConnection(
    private val distance: Float,
    private val horizontal: Boolean,
    private val reversed: Boolean,
    private val atEnd: () -> Boolean,
) : NestedScrollConnection {
    var onLeave: () -> Unit = {}
    private var pulled = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || !atEnd()) {
            pulled = 0f
            return Offset.Zero
        }
        // Content moves against the finger: pulling toward the next page leaves a negative delta.
        val raw = if (horizontal) available.x else available.y
        val toward = if (reversed) raw else -raw
        if (toward > 0) pulled += toward
        if (pulled > distance) {
            pulled = 0f
            onLeave()
        }
        return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        pulled = 0f
        return Velocity.Zero
    }
}
