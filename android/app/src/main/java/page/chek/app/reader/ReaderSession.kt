package page.chek.app.reader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.Locator
import page.chek.app.data.api.ProgressUpdate
import page.chek.app.data.api.PublicationKind
import page.chek.app.data.api.asChekError
import page.chek.app.data.api.pages
import page.chek.app.data.api.progress
import page.chek.app.data.api.saveProgress
import page.chek.app.data.api.sourceChapterContent
import page.chek.app.data.api.sourceImageUrl
import java.io.File
import kotlin.math.abs

/** What's open, once its bytes or pages are at hand. */
sealed interface OpenedContent {
    /** A reflowable book for Chek Reader for the web; [format] is `epub`, `txt`, `md` or `html`. */
    data class Book(val file: File, val format: String) : OpenedContent

    /** Page images, as Coil models: [CbzPage]s or authorized [ImageRequest]s. */
    data class Comic(val pages: List<Any>, val rightToLeft: Boolean) : OpenedContent

    data class Pdf(val file: File) : OpenedContent
}

sealed interface ReaderPhase {
    data object Loading : ReaderPhase
    /** A server's file on its way, 0 to 1, or null while its size isn't known. */
    data class Downloading(val fraction: Float?) : ReaderPhase
    data class Ready(val content: OpenedContent) : ReaderPhase
    data class Failed(val failure: ReaderFailure) : ReaderPhase
}

/** Where the reader is, for the controls and for saving. */
data class ReaderLocation(
    val locator: Locator,
    /** 0 to 1 through the whole publication. */
    val progression: Double,
    /** 1-based, of [count]. */
    val position: Int,
    val count: Int,
    val chapter: String? = null,
    val atEnd: Boolean = false,
    /** What the controls say about it. */
    val label: String = "$position of $count",
    /** Whether the slider moves page by page, as in comics, or through the whole book. */
    val scrubsPages: Boolean = true,
    /** The first page showing, where [position] is the last: they differ on a spread, and past the end it's the page after the last. */
    val firstPosition: Int = position,
    /** For a book, whether the reader turned to this page, rather than it being laid out under them. */
    val turned: Boolean? = null,
)

data class TocEntry(val title: String, val href: String, val depth: Int)

/** Turns pages in whichever view is showing; each view gives one. */
interface ReaderNavigator {
    fun next()
    fun previous()
    fun goToProgression(progression: Double)
    fun goTo(locator: Locator)
    fun goToHref(href: String) {}
    fun goToPage(index: Int) = Unit
    /** Asks which chapter is at [progression], for the slider's preview; the answer comes to [ReaderSession.scrubChapter]. */
    fun chapterAt(progression: Double) = Unit
}

/** A place another device saved that differs from this one. */
data class OtherDevicePosition(
    val locator: Locator,
    val device: String?,
    val updatedAt: String?,
    /** The server's revision of it, which the reader's choice is saved on top of. */
    val revision: Long = 0,
)

/**
 * Owns one open publication: loading it, where the reader is, and saving
 * that here and on the server. Made fresh for each [ReadingItem].
 */
@Stable
class ReaderSession(val item: ReadingItem, private val app: AppContainer, private val scope: CoroutineScope) {
    var phase by mutableStateOf<ReaderPhase>(ReaderPhase.Loading)
        private set
    /** Whether a book's own pages turn right to left, once it has opened. */
    var bookRightToLeft by mutableStateOf(false)
    var location by mutableStateOf<ReaderLocation?>(null)
        private set
    var toc by mutableStateOf<List<TocEntry>>(emptyList())
    /** The chapter under the slider while it's dragged through a book. */
    var scrubChapter by mutableStateOf<String?>(null)
    var navigator: ReaderNavigator? = null
    var otherDevice by mutableStateOf<OtherDevicePosition?>(null)
        private set
    /** The terms an openly licensed chapter came with, as its site gave them. */
    var rights by mutableStateOf<page.chek.app.data.api.Rights?>(null)
        private set

    /** Where to open: the saved place here, else where the item says. */
    // A chapter marked finished by hand is saved with an empty href: no real place to open at.
    var start: Locator? = app.progress.position(item.ref.storageKey)?.locator?.takeIf { it.href.isNotEmpty() }
        ?: item.startLocator?.takeIf { it.href.isNotEmpty() }
        private set

    // Asked for each time, so trying again after signing in again uses the new session.
    private val client: ChekClient? get() = item.ref.serverId?.let { app.servers.client(it) }
    private var revision: Long = app.progress.position(item.ref.storageKey)?.revision ?: 0
    private var localSave: Job? = null
    private var serverSave: Job? = null
    /** The last place sent to the server that got no answer at all. */
    private var unanswered: Locator? = null

    private var loading: Job? = null
    // A view opens at the place only when it's one to pick up from: a
    // finished book starts over, and a chapter read into backwards opens at its end.
    private val newPlaces = NewPlaces(start.takeUnless { item.startsAtEnd })
    /** The last place the reader turned to, which is the one kept. */
    private var keptPlace: ReaderLocation? = null

    fun load() {
        phase = ReaderPhase.Loading
        // Trying again replaces the earlier attempt, so a slow first answer can't land over the second.
        loading?.cancel()
        loading = scope.launch {
            phase = try {
                ReaderPhase.Ready(open())
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // The failure view offers to sign in only once the session is known to be gone.
                if (e is ChekError.Unauthorized) client?.let { c -> item.ref.serverId?.let { app.servers.sessionExpired(it, c.token) } }
                ReaderPhase.Failed(ReaderFailure.of(e, item.kind))
            }
        }
        scope.launch { syncFromServer() }
        comments?.let { scope.launch { it.look() } }
    }

    /** The chapter's comments from its site, for a chapter read from one. */
    val comments: ChapterComments? = (item.content as? ReadingContent.SourceChapter)?.chapter?.let { ChapterComments(it, app) }

    /** How many comments the chapter has, once known. */
    val commentCount: Int? get() = comments?.count

    private suspend fun open(): OpenedContent = when (val content = item.content) {
        is ReadingContent.LocalFile -> openFile(content.file, content.format.lowercase(), content.isRightToLeft)
        is ReadingContent.ServerPublication -> {
            val client = client ?: throw ChekError.Unauthorized
            val format = content.format.lowercase()
            if (item.kind == PublicationKind.Comic && format !in setOf("pdf")) {
                val pages = client.pages(content.publicationId).sortedBy { it.index }
                OpenedContent.Comic(pages.map { authorized(client, client.pageUrl(content.publicationId, it.index).toString()) }, false)
            } else {
                val file = download(client, content)
                openFile(file, format)
            }
        }
        is ReadingContent.SourceChapter -> {
            val client = client ?: throw ChekError.Unauthorized
            val chapter = content.chapter
            // One call says whether the chapter is pages or a file, whatever the site's kind suggested.
            val answer = client.sourceChapterContent(chapter.source, chapter.chapterId)
            rights = answer.rights?.takeIf { it.license != null || it.attribution != null || it.sourceUrl != null }
            val pages = answer.pages
            val file = answer.file
            when {
                answer.format == "images" || (file == null && pages != null) -> {
                    val list = pages.orEmpty()
                    if (list.isEmpty()) throw ReaderFailure.Damaged
                    OpenedContent.Comic(list.map { authorized(client, client.sourceImageUrl(it.url).toString()) }, chapter.isRightToLeft)
                }
                file != null -> {
                    val format = when {
                        answer.format == "pdf" || file.mediaType.contains("pdf") -> "pdf"
                        else -> "epub"
                    }
                    val name = "source-${chapter.serverId.hashCode()}-${chapter.source.hashCode()}-${chapter.chapterId.hashCode()}.$format"
                    openFile(download(client, client.sourceImageUrl(file.url), name), format)
                }
                else -> throw ReaderFailure.Unsupported
            }
        }
    }

    private suspend fun openFile(file: File, format: String, rightToLeft: Boolean = false): OpenedContent = when (format) {
        "epub", "txt", "text", "md", "markdown" -> OpenedContent.Book(file, format)
        "pdf" -> OpenedContent.Pdf(file)
        "cbz", "zip" -> {
            val pages = withContext(Dispatchers.IO) { cbzPages(file) }
            if (pages.isEmpty()) throw ReaderFailure.Damaged
            OpenedContent.Comic(pages, rightToLeft)
        }
        else -> throw ReaderFailure.Unsupported
    }

    private fun authorized(client: ChekClient, url: String): ImageRequest {
        // By host, not by prefix: "https://a.example" is a prefix of "https://a.example.evil".
        return ImageRequest.Builder(app.context).data(url).apply {
            if (client.owns(url) && client.token != null) {
                httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer ${client.token}").build())
            }
        }.build()
    }

    private fun readerCache() = File(app.context.cacheDir, "reader").apply { mkdirs() }

    /** Server files are read from a copy here, kept until the cache is cleared. */
    private suspend fun download(client: ChekClient, content: ReadingContent.ServerPublication): File =
        download(client, client.fileUrl(content.publicationId), "${content.serverId.hashCode()}-${content.publicationId}.${content.format.lowercase()}")

    private suspend fun download(client: ChekClient, url: okhttp3.HttpUrl, name: String): File {
        val file = File(readerCache(), name)
        if (file.exists() && file.length() > 0) return file
        val response = client.execute(client.request(url).get().build())
        response.use {
            client.check(it)
            val total = it.body.contentLength()
            // Only a file big enough to keep someone waiting says how far along it is.
            if (total <= 0 || total > 2_000_000) phase = ReaderPhase.Downloading(null)
            withContext(Dispatchers.IO) {
                val partial = File(file.path + ".part")
                partial.outputStream().use { out ->
                    val input = it.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    var shown = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        copied += read
                        if (total > 2_000_000) {
                            val percent = (copied * 100 / total).toInt()
                            if (percent != shown) {
                                shown = percent
                                withContext(Dispatchers.Main) { phase = ReaderPhase.Downloading(percent / 100f) }
                            }
                        }
                    }
                }
                partial.renameTo(file)
            }
        }
        return file
    }

    /** Learns the server's revision, and asks when another device is elsewhere. */
    private suspend fun syncFromServer() {
        val ref = item.ref as? PublicationRef.Server ?: return
        val client = client ?: return
        val remote = runCatching { client.progress(ref.publicationId) }.getOrNull() ?: return
        val here = app.progress.position(item.ref.storageKey)
        val remoteRevision = remote.revision
        val remoteLocator = remote.locator
        if (remoteLocator == null) {
            revision = remoteRevision
            if (wasMarkedUnread(remote, here)) {
                startOver()
                return
            }
            // The server has no place. One that went up from here before was
            // lost there, as after a restore from a backup, so it goes again.
            if (here != null && (here.revision ?: 0) > 0) saveToServer(here.locator, immediately = true)
            return
        }
        if (remoteRevision > (here?.revision ?: 0)) {
            val there = remoteLocator.locations.totalProgression ?: remoteLocator.locations.progression ?: 0.0
            // Opened from somewhere that didn't know the server's place: go there without asking.
            if (here == null && item.startLocator == null) {
                revision = remoteRevision
                // Both: a view can be set up but not yet open, and a view that opens later reads start.
                start = remoteLocator
                arriveAt(remoteLocator)
                navigator?.goTo(remoteLocator)
                return
            }
            val hereProgression = here?.progression ?: (item.startLocator?.locations?.totalProgression ?: 0.0)
            if (abs(there - hereProgression) > 0.005) {
                // A save already waiting to go would replace the other
                // device's place before the reader has chosen.
                serverSave?.cancel()
                otherDevice = OtherDevicePosition(remoteLocator, remote.device, remote.updatedAt, remoteRevision)
                // Until the reader chooses, this device's place stays on the
                // revision it was read on, so closing the book instead of
                // answering asks again next time and replaces nothing.
                return
            }
        }
        revision = remoteRevision
    }

    fun useOtherDevice() {
        val prompt = otherDevice ?: return
        otherDevice = null
        revision = maxOf(revision, prompt.revision)
        arriveAt(prompt.locator)
        navigator?.goTo(prompt.locator)
    }

    /**
     * Takes a place the server holds as this device's own, before going
     * to it. The page it lands on isn't sent back: on this screen it
     * starts somewhere else than the place does, and saving that would
     * move the place for the device that left it.
     */
    private fun arriveAt(locator: Locator) {
        localSave?.cancel()
        serverSave?.cancel()
        keptPlace = null
        newPlaces.arriveAt(locator, opensThere = navigator == null)
        app.progress.save(
            item.ref.storageKey,
            SavedPosition(
                locator,
                locator.locations.totalProgression ?: locator.locations.progression ?: 0.0,
                revision = revision,
                title = item.title,
                chapter = item.chapter,
            ),
        )
    }

    /** Forgets this device's place, and goes to the beginning. */
    private fun startOver() {
        localSave?.cancel()
        serverSave?.cancel()
        keptPlace = null
        app.progress.remove(item.ref.storageKey)
        // Both: a view that opens later reads start.
        start = null
        navigator?.goToProgression(0.0)
    }

    fun keepThisDevice() {
        val prompt = otherDevice ?: return
        otherDevice = null
        revision = maxOf(revision, prompt.revision)
        // The place as it was kept, which the page showing only holds.
        val mine = keptPlace?.locator ?: app.progress.position(item.ref.storageKey)?.locator ?: location?.locator
        mine?.let { saveToServer(it, immediately = true) }
    }

    fun onLocation(place: ReaderLocation) {
        location = place
        if (!newPlaces.isNew(place)) return
        keptPlace = place
        localSave?.cancel()
        localSave = scope.launch {
            delay(400)
            app.progress.save(
                item.ref.storageKey,
                savedPosition(place),
            )
        }
        saveToServer(place.locator, immediately = false)
    }

    /** A place as it's kept here: waiting to be sent, when it's a server publication's. */
    private fun savedPosition(place: ReaderLocation) = SavedPosition(
        place.locator,
        place.progression,
        revision = revision,
        unsent = item.ref is PublicationRef.Server,
        title = item.title,
        chapter = item.chapter,
    )

    private fun saveToServer(locator: Locator, immediately: Boolean) {
        val ref = item.ref as? PublicationRef.Server ?: return
        val client = client ?: return
        if (otherDevice != null) return
        serverSave?.cancel()
        serverSave = scope.launch {
            if (!immediately) delay(2_000)
            var wait = 10_000L
            var sentAgain = false
            while (true) {
                try {
                    revision = client.saveProgress(ref.publicationId, ProgressUpdate(revision, locator)).revision
                    unanswered = null
                    noteSaved(locator, revision)
                    return@launch
                } catch (e: ChekError.ProgressConflict) {
                    val own = unanswered
                    unanswered = null
                    when (val answer = conflictAnswer(e.current, locator, own)) {
                        is ConflictAnswer.Ask -> {
                            otherDevice = answer.other
                            return@launch
                        }
                        ConflictAnswer.CatchUp -> {
                            revision = e.current.revision
                            noteSaved(locator, revision)
                            return@launch
                        }
                        ConflictAnswer.SendAgain -> {
                            if (sentAgain) return@launch
                            sentAgain = true
                            revision = e.current.revision
                        }
                    }
                } catch (e: Throwable) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    // The place is kept here either way. Offline, it goes
                    // again shortly without waiting for a page turn; signed
                    // out, it goes when the app next opens signed in.
                    if (!e.asChekError().isWorthSendingAgain()) return@launch
                    // It may have arrived all the same, with only the answer lost.
                    unanswered = locator
                    delay(wait)
                    wait = (wait * 2).coerceAtMost(120_000)
                }
            }
        }
    }

    /** Sends the last place before closing, without waiting for the debounce. */
    fun flush() {
        localSave?.cancel()
        // A place the server already has isn't marked to be sent again.
        val kept = app.progress.position(item.ref.storageKey)
        keptPlace?.let { place ->
            if (kept == null || kept.locator != place.locator) app.progress.save(item.ref.storageKey, savedPosition(place))
        }
        if (item.ref !is PublicationRef.Server) return
        // The reader is choosing between two places; this one stays here.
        if (otherDevice != null) return
        serverSave?.cancel()
        // The screen's scope ends with it, so this outlives the reader on
        // the app's own. It sends this place and any other still waiting.
        val app = app
        kotlinx.coroutines.GlobalScope.launch { runCatching { app.sendUnsentPlaces() } }
    }

    private fun noteSaved(locator: Locator, revision: Long) = app.progress.noteSent(item.ref.storageKey, locator, revision)

    companion object {
        /** A comic page's locator, as Chek Reader's `comicLocator`. */
        fun comicLocator(index: Int, count: Int, type: String = "image/jpeg"): Locator = Locator(
            href = "pages/${index + 1}",
            type = type,
            locations = Locator.Locations(
                progression = 0.0,
                position = index + 1,
                totalProgression = if (count > 0) index.toDouble() / count else 0.0,
            ),
        )

        /** A PDF page's locator, as Chek Reader's `pdfLocator`. */
        fun pdfLocator(index: Int, count: Int): Locator {
            val progression = if (count > 0) index.toDouble() / count else 0.0
            return Locator(
                href = "publication.pdf",
                type = "application/pdf",
                locations = Locator.Locations(
                    fragments = listOf("page=${index + 1}"),
                    progression = progression,
                    position = index + 1,
                    totalProgression = progression,
                ),
            )
        }

        /** The page a comic or PDF locator names, from 0, as `comicPageIndex` reads it. */
        fun pageIndex(locator: Locator?, count: Int): Int? {
            if (locator == null || count <= 0) return null
            Regex("^pages/(\\d+)$").find(locator.href)?.let { match ->
                val number = match.groupValues[1].toInt()
                return if (number in 1..count) number - 1 else null
            }
            locator.locations.fragments?.firstNotNullOfOrNull { Regex("^page=(\\d+)$").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                ?.let { return (it - 1).coerceIn(0, count - 1) }
            locator.locations.position?.takeIf { it >= 1 }?.let { return (it - 1).coerceIn(0, count - 1) }
            locator.locations.totalProgression?.takeIf { it in 0.0..1.0 }?.let { return (it * count).toInt().coerceIn(0, count - 1) }
            return null
        }
    }
}

