@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import page.chek.app.data.api.Locator
import java.io.File

/** An open PDF. PdfRenderer draws one page at a time, so drawing takes turns. */
class PdfPages(file: File) : AutoCloseable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private val lock = Mutex()
    val count: Int = renderer.pageCount

    private var closed = false

    suspend fun render(index: Int, width: Int): Bitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            check(!closed) { "The PDF is closed." }
            renderer.openPage(index).use { page ->
                // A very tall page (a receipt, a scroll) at full width would need more memory than the app has.
                val scale = minOf(width.toFloat() / page.width.coerceAtLeast(1), 6000f / page.height.coerceAtLeast(1))
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }

    // Closing while a page is drawing crashes PdfRenderer, so it waits its turn off the main thread.
    override fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            lock.withLock {
                closed = true
                runCatching { renderer.close() }
                runCatching { descriptor.close() }
            }
        }
    }
}

@Composable
fun PdfReader(
    session: ReaderSession,
    pdf: OpenedContent.Pdf,
    background: Color,
    onTap: () -> Unit,
    onFailure: (ReaderFailure) -> Unit,
    foreground: Color = Color.Unspecified,
    end: ChapterEnd? = null,
    onOpenNext: () -> Unit = {},
    turn: ReaderSettings.PageTurn = ReaderSettings.PageTurn.Slide,
) {
    val pages = remember(pdf) { runCatching { PdfPages(pdf.file) } }
    val document = pages.getOrNull()
    DisposableEffect(document) { onDispose { document?.close() } }
    if (document == null) {
        LaunchedEffect(Unit) {
            onFailure(if (pages.exceptionOrNull() is SecurityException) ReaderFailure.Protected else ReaderFailure.Damaged)
        }
        return
    }
    val count = document.count
    // As in comics and on iOS, what's next is a page after the last.
    val hasEnd = end != null
    val pager = rememberPagerState(initialPage = ReaderSession.pageIndex(session.start, count) ?: 0) { count + if (hasEnd) 1 else 0 }
    val openNext by rememberUpdatedState(onOpenNext)
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    val currentSession by rememberUpdatedState(session)

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            val past = settled >= count
            val index = settled.coerceAtMost(count - 1)
            currentSession.onLocation(
                ReaderLocation(
                    locator = ReaderSession.pdfLocator(index, count),
                    progression = if (past) 1.0 else (index + 1).toDouble() / count,
                    position = index + 1,
                    count = count,
                    atEnd = past || index == count - 1,
                    // Past the last page "20 of 20" would say you're still on it.
                    label = if (past) "Finished" else "${index + 1} of $count",
                )
            )
        }
    }
    DisposableEffect(pager) {
        session.navigator = object : ReaderNavigator {
            override fun next() { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pager.pageCount - 1), animationSpec = turnSpring(turn)) } }
            override fun previous() { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0), animationSpec = turnSpring(turn)) } }
            override fun goToProgression(progression: Double) = goToPage((progression * (count - 1)).toInt())
            override fun goTo(locator: Locator) { ReaderSession.pageIndex(locator, count)?.let(::goToPage) }
            override fun goToPage(index: Int) { scope.launch { pager.scrollToPage(index.coerceIn(0, count - 1)) } }
        }
        onDispose { session.navigator = null }
    }

    // Twice the screen's width, so a zoomed page stays sharp.
    val width = with(LocalDensity.current) { (LocalConfiguration.current.screenWidthDp.dp.toPx() * 2).toInt().coerceAtMost(3000) }

    HorizontalPager(
        state = pager,
        userScrollEnabled = !zoomed,
        beyondViewportPageCount = 1,
        flingBehavior = pageTurnFling(pager, turn),
        modifier = Modifier.fillMaxSize().background(background),
    ) { index ->
        Box(Modifier.fillMaxSize().pageTurn(pager, index, turn, reversed = false, paper = pageBack(background))) {
            if (index >= count) {
                ChapterEndPage(
                    end!!, if (foreground == Color.Unspecified) Color.Gray else foreground,
                    onOpenNext = { openNext() },
                    modifier = Modifier.pointerInput(Unit) { detectTapGestures { onTap() } },
                )
            } else {
                ZoomablePage(
                    onTap = { zone ->
                        when (zone) {
                            TapZone.Center -> onTap()
                            TapZone.Start -> session.navigator?.previous()
                            TapZone.End -> session.navigator?.next()
                        }
                    },
                    onZoomedChange = { zoomed = it },
                ) {
                    val bitmap by produceState<Bitmap?>(null, index, width) {
                        value = runCatching { document.render(index, width) }.getOrNull()
                    }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val shown = bitmap
                        if (shown != null) {
                            Image(shown.asImageBitmap(), contentDescription = "Page ${index + 1}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        } else {
                            LoadingIndicator(color = Color.Gray.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}
