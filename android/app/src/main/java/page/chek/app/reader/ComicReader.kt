@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val spreads = when (settings.spreads) {
                    ReaderSettings.Spreads.Single -> false
                    ReaderSettings.Spreads.Double -> true
                    ReaderSettings.Spreads.Automatic -> maxWidth > maxHeight
                }
                // A new layout is a new pager, opened where the reader was.
                key(spreads) {
                    val at = session.location?.let { it.position - 1 } ?: startIndex
                    ComicPager(session, comic, at.coerceIn(0, count - 1), spreads, settings.isRightToLeft(comic.rightToLeft), end, foreground, report, onTap, onOpenNext, comments, background)
                }
            }
        }
    }
}

@Composable
private fun ComicPager(
    session: ReaderSession,
    comic: OpenedContent.Comic,
    startIndex: Int,
    spreads: Boolean,
    rightToLeft: Boolean,
    end: ChapterEnd?,
    foreground: Color,
    report: (Int) -> Unit,
    onTap: () -> Unit,
    onOpenNext: () -> Unit,
    comments: ChapterEndComments?,
    background: Color,
) {
    val app = LocalApp.current
    val count = comic.pages.size
    val hasEnd = end != null
    val screens = remember(count, spreads) { comicScreens(count, spreads) }
    fun screenOf(page: Int) = screens.indexOfFirst { page in it }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = screenOf(startIndex)) { screens.size + if (hasEnd) 1 else 0 }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val currentReport by rememberUpdatedState(report)
    val openNext by rememberUpdatedState(onOpenNext)

    LaunchedEffect(pager) {
        // A spread counts as its last page read, so the last spread reaches the end.
        snapshotFlow { pager.settledPage }.collect { screen ->
            val pages = screens.getOrNull(screen)
            if (pages != null && pages.size > 1) {
                // A spread says both its pages, as a printed book's would.
                val last = pages.last()
                session.onLocation(
                    ReaderLocation(
                        locator = ReaderSession.comicLocator(last, count),
                        progression = (last + 1).toDouble() / count,
                        position = last + 1,
                        count = count,
                        atEnd = last == count - 1,
                        label = "${pages.first() + 1}–${last + 1} of $count",
                        firstPosition = pages.first() + 1,
                    )
                )
            } else if (pages != null) {
                currentReport(pages.last())
            } else if (screen == screens.size && count > 0) {
                // Past the last page "20 of 20" would say you're still on it; the chapter is finished.
                session.onLocation(
                    ReaderLocation(
                        locator = ReaderSession.comicLocator(count - 1, count),
                        progression = 1.0,
                        position = count,
                        count = count,
                        atEnd = true,
                        label = "Finished",
                        firstPosition = count + 1,
                    )
                )
            }
        }
    }
    DisposableEffect(pager) {
        session.navigator = object : ReaderNavigator {
            override fun next() { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pager.pageCount - 1)) } }
            override fun previous() { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }
            override fun goToProgression(progression: Double) = goToPage((progression * (count - 1)).toInt())
            override fun goTo(locator: Locator) { ReaderSession.pageIndex(locator, count)?.let(::goToPage) }
            override fun goToPage(index: Int) { scope.launch { pager.scrollToPage(screenOf(index.coerceIn(0, count - 1))) } }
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
        Box(Modifier.fillMaxSize()) {
        if (index >= screens.size) {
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
                modifier = Modifier.readerPage(pageName(screens[index]), onTap) { session.navigator },
            ) {
                val pages = screens[index]
                if (pages.size == 1) {
                    PageImage(comic.pages[pages[0]], app, Modifier.fillMaxSize(), ContentScale.Fit)
                } else {
                    // The pages meet at the gutter; right to left, the first is on the right.
                    Row(Modifier.fillMaxSize()) {
                        val ordered = if (rightToLeft) pages.reversed() else pages
                        ordered.forEachIndexed { side, page ->
                            PageImage(
                                comic.pages[page], app,
                                Modifier.weight(1f).fillMaxSize(),
                                ContentScale.Fit,
                                alignment = if (side == 0) Alignment.CenterEnd else Alignment.CenterStart,
                            )
                        }
                    }
                }
            }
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

    StripZoom {
    LazyColumn(
        state = list,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(leaving)
            .pointerInput(Unit) { detectTapGestures { onTap() } },
    ) {
        itemsIndexed(comic.pages, key = { index, _ -> index }) { index, page ->
            PageImage(
                page, app,
                Modifier.fillMaxWidth().readerPage(pageName(listOf(index)), onTap) { session.navigator },
                ContentScale.FillWidth,
            )
        }
        if (end != null) {
            item(key = "end") { ChapterEndPage(end, foreground, onOpenNext = { openNext() }, fill = false, comments = comments) }
        }
    }
    }
}

/**
 * Pinch zoom over the whole strip. Two fingers zoom and pan; one finger
 * still scrolls the strip, and moves across it while zoomed in, so a wide
 * panel can be read edge to edge.
 */
@Composable
private fun StripZoom(content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun clamp(value: Offset, at: Float): Offset {
        val maxX = size.width * (at - 1) / 2
        val maxY = size.height * (at - 1) / 2
        return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        // The strip sees each event after this, so a pinch is kept from scrolling it.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.count { it.pressed }
                        if (pressed > 1) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 4f)
                            offset = if (next <= 1.01f) Offset.Zero else clamp(offset + event.calculatePan(), next)
                            scale = next
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1.01f) {
                            // Across is panning; down is left to the strip.
                            offset = clamp(offset.copy(x = offset.x + event.calculatePan().x), scale)
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    ) {
        content()
    }
}

@Composable
private fun PageImage(
    model: Any,
    app: page.chek.app.AppContainer,
    modifier: Modifier,
    scale: ContentScale,
    alignment: Alignment = Alignment.Center,
) {
    var state by remember(model) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(
        modifier = if (state is AsyncImagePainter.State.Success) modifier else modifier.heightIn(min = 480.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            // The page around it says which one it is.
            contentDescription = null,
            imageLoader = app.readerImages,
            contentScale = scale,
            alignment = alignment,
            onState = { state = it },
            modifier = if (scale == ContentScale.FillWidth) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
        )
        if (state is AsyncImagePainter.State.Loading) {
            LoadingIndicator(color = Color.Gray.copy(alpha = 0.5f))
        }
    }
}

/**
 * The screens a comic's pages show on, as Chek Reader's spreads: with
 * spreads the cover stands alone and the rest pair up, 2 and 3, 4 and 5.
 */
fun comicScreens(count: Int, spreads: Boolean): List<List<Int>> {
    if (!spreads) return List(count) { listOf(it) }
    val screens = mutableListOf<List<Int>>()
    var start = 0
    while (start < count) {
        val pages = if (start == 0 || start + 1 >= count) listOf(start) else listOf(start, start + 1)
        screens += pages
        start += pages.size
    }
    return screens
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
