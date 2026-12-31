@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import page.chek.app.LocalApp
import page.chek.app.data.api.PublicationKind
import page.chek.app.nav.LocalRouter
import page.chek.app.library.library
import page.chek.app.settings.appearance
import page.chek.app.ui.theme.ChekTheme
import page.chek.app.ui.theme.ColorMode

private enum class ReaderSheet { None, Contents, Appearance, Comments }

/** Full-screen reading, edge to edge, with quiet controls a tap away. */
@Composable
fun ReaderScreen(item: ReadingItem, onClose: () -> Unit) {
    // A new item, such as the next chapter, is a new session.
    key(item.ref.storageKey) {
        ReaderContent(item, onClose)
    }
}

/**
 * Light or dark as the page is, for the bars, sheets and dialogs alike: a
 * light sheet over a dark page flashes, and the reverse looks unfinished.
 */
@Composable
private fun ReaderColors(dark: Boolean, content: @Composable () -> Unit) {
    val app = LocalApp.current
    val appearance by app.appearance.state.collectAsState()
    ChekTheme(
        theme = appearance.theme,
        mode = if (dark) ColorMode.Dark else ColorMode.Light,
        phoneColors = appearance.phoneColors,
        content = content,
    )
}

@Composable
private fun ReaderContent(item: ReadingItem, onClose: () -> Unit) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val session = remember { ReaderSession(item, app, scope) }
    LaunchedEffect(session) { session.load() }

    val neighbors by produceState<ReadingNeighbors?>(null, item) { value = ReadingNeighbors.find(app, item) }
    val allSettings by app.readerSettings.all.collectAsState()
    val settings = remember(allSettings) { app.readerSettings.settings(item.settingsKey) }
    // As on iOS, comics read on dark unless a background is picked, so the
    // art's edges and the controls never glare white around a page.
    val theme = ResolvedTheme.of(settings.theme, isSystemInDarkTheme() || item.kind == PublicationKind.Comic)
    val chrome = ReaderChrome(theme.background, theme.foreground)

    var controlsShown by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(ReaderSheet.None) }
    var lateFailure by remember { mutableStateOf<ReaderFailure?>(null) }

    KeepScreenOn()

    val volumeButtons by app.readerSettings.turnsWithVolumeButtons.collectAsState()
    // TalkBack can't make the tap that shows the controls, so with it they stay.
    val keepsControls = rememberKeepsControls()
    val controlsUp = controlsShown || keepsControls
    SystemBars(visible = controlsUp || sheet != ReaderSheet.None, lightContent = theme == ResolvedTheme.Dark)
    val rightToLeft = ((session.phase as? ReaderPhase.Ready)?.content as? OpenedContent.Comic)
        ?.let { settings.isRightToLeft(it.rightToLeft) && settings.readingMode != ReaderSettings.ReadingMode.Webtoon } == true
    WindowKeys(enabled = sheet == ReaderSheet.None && session.phase is ReaderPhase.Ready) { code, shift ->
        when (readerKey(code, controlsUp, rightToLeft || session.bookRightToLeft, volumeButtons, shift)) {
            ReaderKey.Next -> session.navigator?.next()
            ReaderKey.Previous -> session.navigator?.previous()
            ReaderKey.ShowControls -> controlsShown = true
            ReaderKey.Close -> {
                session.flush()
                onClose()
            }
            null -> return@WindowKeys false
        }
        true
    }

    // As on iOS, turning a page puts the controls away, unless a panel is open.
    val place = session.location?.locator
    var lastPlace by remember { mutableStateOf<page.chek.app.data.api.Locator?>(null) }
    LaunchedEffect(place) {
        val before = lastPlace
        lastPlace = place
        if (before != null && place != null && !before.isSamePlace(place) && sheet == ReaderSheet.None) controlsShown = false
    }

    val close = {
        session.flush()
        onClose()
    }
    val openNeighbor: (ReadingItem) -> Unit = { next ->
        session.flush()
        router.replaceReading(next)
    }
    BackHandler { close() }

    // What opened decides, since a site's kind is a guess: a mostly-comics site can serve a chapter as an EPUB.
    val isBook = when (val opened = session.phase) {
        is ReaderPhase.Ready -> opened.content is OpenedContent.Book
        else -> item.kind == PublicationKind.Book || item.kind == PublicationKind.Text
    }
    val chapter = (item.content as? ReadingContent.SourceChapter)?.chapter
    // Turned off, a chapter reads with no bubble and no link to comments, as on iOS.
    val showsComments by app.readerSettings.showsComments.collectAsState()
    val commented = chapter?.takeIf { showsComments }
    val end = neighbors?.let { ChapterEnd(it.next, it.isChapters) }
        // In a series, as on iOS, the last one says so rather than stopping dead.
        ?.takeIf { it.next != null || it.isChapters || item.series != null }

    ReaderColors(dark = theme == ResolvedTheme.Dark) {
    Box(Modifier.fillMaxSize().background(theme.background)) {
        val failure = lateFailure ?: (session.phase as? ReaderPhase.Failed)?.failure
        val phase = session.phase
        when {
            failure != null -> CompositionLocalProvider(LocalContentColor provides theme.foreground) {
                val accounts by app.servers.accounts.collectAsState()
                val signedOut = item.ref.serverId?.takeIf { item.content !is ReadingContent.LocalFile && !app.servers.isSignedIn(it) }
                    ?.let { id -> accounts.firstOrNull { it.id == id } }
                ReaderFailureView(
                    failure, item.kind,
                    onRetry = { lateFailure = null; session.load() },
                    onClose = close,
                    signedOutOf = signedOut?.name,
                    onSignIn = {
                        close()
                        signedOut?.let { router.push(page.chek.app.nav.Routes.SignIn(it.id)) }
                    },
                    // As on iOS, a file on this device that can't be read can be deleted from Chek.
                    onDelete = (item.ref as? PublicationRef.Local)
                        ?.takeIf {
                            // Not for a page that stopped drawing after it opened, which trying again can fix.
                            item.content is ReadingContent.LocalFile && (failure is ReaderFailure.Damaged ||
                                failure is ReaderFailure.Unsupported || (failure is ReaderFailure.Other && lateFailure == null))
                        }
                        ?.let { ref ->
                            {
                                app.library.book(ref.bookId)?.let { app.library.remove(listOf(it)) }
                                onClose()
                            }
                        },
                    title = item.title,
                )
            }
            phase is ReaderPhase.Ready -> {
                when (val content = phase.content) {
                    is OpenedContent.Book -> {
                        // The book opens once what's after it is known, since its end page is drawn at open.
                        val known = neighbors
                        // Taps come from the page; if it never gets as far as a place, the controls
                        // come up on their own so there's always a way to close or change settings.
                        LaunchedEffect(content) {
                            kotlinx.coroutines.delay(4_000)
                            if (session.location == null) controlsShown = true
                        }
                        if (known != null) {
                            BookReader(
                                session = session,
                                book = content,
                                settings = settings,
                                theme = theme,
                                after = end?.book,
                                before = known.previous?.let { BookEnd(if (known.isChapters) "Previous Chapter" else "Previous in Series", it.title) },
                                onTap = { controlsShown = !controlsShown },
                                onLeave = { toward ->
                                    val target = if (toward == "after") known.next else known.previous
                                    target?.let { openNeighbor(if (toward == "after") it else it.copy(startsAtEnd = true)) }
                                },
                                onFailure = { lateFailure = it },
                                comments = commented?.let { ChapterEndComments(session.commentCount) { sheet = ReaderSheet.Comments } },
                                accent = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                                // Bars hide while reading, but a camera cutout stays, so text keeps clear of it.
                                modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout),
                            )
                        }
                    }
                    is OpenedContent.Comic -> ComicReader(
                        session = session,
                        comic = content,
                        settings = settings,
                        background = theme.background,
                        foreground = theme.foreground,
                        end = end,
                        onTap = { controlsShown = !controlsShown },
                        onOpenNext = { end?.next?.let(openNeighbor) },
                        comments = commented?.let { ChapterEndComments(session.commentCount) { sheet = ReaderSheet.Comments } },
                    )
                    is OpenedContent.Pdf -> PdfReader(
                        session = session,
                        pdf = content,
                        background = theme.background,
                        onTap = { controlsShown = !controlsShown },
                        onFailure = { lateFailure = it },
                        foreground = theme.foreground,
                        end = end,
                        onOpenNext = { end?.next?.let(openNeighbor) },
                    )
                }
            }
            phase is ReaderPhase.Downloading -> CompositionLocalProvider(LocalContentColor provides theme.foreground) {
                DownloadingView(phase.fraction, isComic = item.kind == PublicationKind.Comic, modifier = Modifier.align(Alignment.Center))
            }
            else -> LoadingIndicator(
                color = theme.foreground.copy(alpha = 0.4f),
                modifier = Modifier.align(Alignment.Center),
            )
        }

        if (failure == null) {
            AnimatedVisibility(
                visible = controlsUp,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                val title = chapter?.chapterTitle ?: item.title
                ReaderTopBar(
                    title = title,
                    // A one-shot's series often shares its title, and saying it twice reads as a glitch.
                    subtitle = (chapter?.seriesTitle ?: item.subtitle ?: item.series)?.takeUnless { it == title },
                    chrome = chrome,
                    isBook = isBook,
                    onClose = close,
                    onContents = { if (phase is ReaderPhase.Ready) sheet = ReaderSheet.Contents },
                    onAppearance = { sheet = ReaderSheet.Appearance },
                )
            }
            // As on iOS, the slider waits for a place: before one there's
            // nothing to slide through, only Close is of any use.
            AnimatedVisibility(
                visible = controlsUp && session.location != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReaderBottomBar(
                    location = session.location,
                    chrome = chrome,
                    neighbors = neighbors ?: ReadingNeighbors.None,
                    commentCount = session.commentCount,
                    showsComments = commented != null,
                    inSeries = chapter != null || item.series != null,
                    onScrub = { fraction ->
                        val count = session.location?.count ?: 1
                        if (isBook) session.navigator?.goToProgression(fraction)
                        else session.navigator?.goToPage((fraction * (count - 1)).roundToInt())
                    },
                    onOpen = openNeighbor,
                    onComments = { sheet = ReaderSheet.Comments },
                    scrubChapter = session.scrubChapter,
                    onScrubbing = { fraction -> if (isBook) session.navigator?.chapterAt(fraction) },
                    rightToLeft = rightToLeft,
                    navigator = { session.navigator },
                )
            }
        }
        ReaderSignInPrompt(session) { accountId ->
            close()
            router.push(page.chek.app.nav.Routes.SignIn(accountId))
        }
    }

    when (sheet) {
        ReaderSheet.None -> Unit
        ReaderSheet.Contents -> (session.phase as? ReaderPhase.Ready)?.let {
            ContentsSheet(
                session = session,
                content = it.content,
                chapters = neighbors?.chapters.orEmpty(),
                onOpenChapter = { chapter -> sheet = ReaderSheet.None; openNeighbor(chapter) },
                onDismiss = { sheet = ReaderSheet.None },
            )
        }
        ReaderSheet.Appearance -> AppearanceSheet(
            settings = settings,
            isBook = isBook,
            onChange = { change -> app.readerSettings.update(item.settingsKey, change) },
            onDismiss = { sheet = ReaderSheet.None },
            turnsWithVolumeButtons = volumeButtons,
            onTurnsWithVolumeButtons = { app.readerSettings.setTurnsWithVolumeButtons(it) },
            // Only a site's chapters have comments to turn off.
            showsCommentSettings = chapter != null,
        )
        ReaderSheet.Comments -> session.comments?.takeIf { showsComments }?.let { CommentsSheet(it, onDismiss = { sheet = ReaderSheet.None }) }
    }

    OtherDevicePrompt(session)
    if (session.phase is ReaderPhase.Ready && lateFailure == null) {
        ReadingHint(
            isScrolled = item.kind == PublicationKind.Comic && settings.readingMode == ReaderSettings.ReadingMode.Webtoon,
            onShow = { controlsShown = false },
        )
    }
    }
}

/** Hides the status and navigation bars while reading, and brings them back with the controls. */
@Composable
private fun SystemBars(visible: Boolean, lightContent: Boolean) {
    val view = LocalView.current
    val activity = LocalContext.current.findActivity() ?: return
    val controller = remember(activity) { WindowCompat.getInsetsController(activity.window, view) }
    DisposableEffect(visible, lightContent) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visible) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
        val wasLight = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = !lightContent
        controller.isAppearanceLightNavigationBars = !lightContent
        // The system's contrast scrim drew a band of another color under the bottom bar.
        if (android.os.Build.VERSION.SDK_INT >= 29) activity.window.isNavigationBarContrastEnforced = false
        onDispose {
            controller.isAppearanceLightStatusBars = wasLight
            controller.isAppearanceLightNavigationBars = wasLight
        }
    }
    DisposableEffect(Unit) {
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Reading is looking without touching, which the screen timeout would take for leaving. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** Whether two places are the same page, as the reader refines one while it lays out. */
private fun page.chek.app.data.api.Locator.isSamePlace(other: page.chek.app.data.api.Locator): Boolean =
    href == other.href && locations.position == other.locations.position &&
        kotlin.math.abs((locations.totalProgression ?: 0.0) - (other.locations.totalProgression ?: 0.0)) < 0.002

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** A server's file on its way, as on iOS: how far along, and that it opens once it's here. */
@Composable
private fun DownloadingView(fraction: Float?, isComic: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
    ) {
        if (fraction != null) {
            val shown by androidx.compose.animation.core.animateFloatAsState(fraction, label = "download")
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(72.dp).semantics(mergeDescendants = true) {
                    contentDescription = "Downloading"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                },
            ) {
                CircularWavyProgressIndicator(progress = { shown }, modifier = Modifier.size(72.dp))
                Text("${(fraction * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            LoadingIndicator()
        }
        Text("Downloading", style = MaterialTheme.typography.titleMedium)
        Text(
            if (isComic) "This comic opens once it has finished downloading." else "This book opens once it has finished downloading.",
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
    }
}
