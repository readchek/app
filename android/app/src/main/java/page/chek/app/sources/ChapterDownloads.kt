package page.chek.app.sources

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.SourceSeriesItem
import kotlinx.serialization.Serializable
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.sourceChapterContent
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.data.servers.ServerStore
import page.chek.app.reader.SourceChapterRef
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/** Where a chapter's download stands. */
sealed interface DownloadState {
    data object None : DownloadState
    /** [fraction] of the pages or bytes so far. */
    data class Downloading(val fraction: Float) : DownloadState
    data object Downloaded : DownloadState
    data class Failed(val error: Throwable) : DownloadState
}

/** What's known of a downloaded chapter's series, kept beside it for showing it offline. */
@Serializable
data class DownloadedChapter(
    val version: Int = 1,
    val serverId: String,
    val source: String,
    val seriesId: String,
    val seriesTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val isRightToLeft: Boolean = false,
    val seriesCoverPath: String? = null,
) {
    val ref: SourceChapterRef
        get() = SourceChapterRef(serverId, source, seriesId, seriesTitle, chapterId, chapterTitle, isRightToLeft, seriesCoverPath)
}

/**
 * Owns the chapters kept on the device for reading offline. A chapter read
 * as pages is kept as a CBZ of its images; one that's a file (EPUB or PDF)
 * as that file. They live under the app's files, in `chapters/`, by server,
 * site and chapter, so clearing the cache doesn't take them.
 */
class ChapterDownloads(private val context: Context, private val servers: ServerStore) {
    private val root = File(context.filesDir, "chapters")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs = mutableMapOf<String, Job>()
    // One at a time, so a long series doesn't hold every connection to the server.
    private val queue = Semaphore(1)
    private val details = mutableMapOf<String, DownloadedChapter>()
    private val _states = MutableStateFlow(scan())
    /** Each chapter's state by [key]; absent means not downloaded. */
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    fun key(server: String, source: String, chapter: String) = "${hex(server)}/${hex(source)}/${hex(chapter)}"

    fun state(server: String, source: String, chapter: String): DownloadState =
        _states.value[key(server, source, chapter)] ?: DownloadState.None

    /** The downloaded copy of a chapter and its format, if there is one. */
    fun localCopy(server: String, source: String, chapter: String): Pair<File, String>? {
        val folder = File(root, key(server, source, chapter)).parentFile ?: return null
        val name = hex(chapter)
        return listOf("cbz", "epub", "pdf").firstNotNullOfOrNull { format ->
            File(folder, "$name.$format").takeIf { it.isFile }?.let { it to format }
        }
    }

    fun download(ref: SourceChapterRef) {
        val key = key(ref.serverId, ref.source, ref.chapterId)
        if (jobs[key]?.isActive == true || _states.value[key] == DownloadState.Downloaded) return
        set(key, DownloadState.Downloading(0f))
        jobs[key] = scope.launch {
            try {
                val client = servers.client(ref.serverId) ?: throw ChekError.Unauthorized
                queue.withPermit { fetch(client, ref) { set(key, DownloadState.Downloading(it)) } }
                val about = DownloadedChapter(
                    serverId = ref.serverId, source = ref.source, seriesId = ref.seriesId, seriesTitle = ref.seriesTitle,
                    chapterId = ref.chapterId, chapterTitle = ref.chapterTitle, isRightToLeft = ref.isRightToLeft,
                    seriesCoverPath = ref.seriesCoverPath,
                )
                details[key] = about
                withContext(Dispatchers.IO) {
                    runCatching { page.chek.app.data.StoreFiles.write(File(root, "$key.json"), ChekJson.encodeToString(DownloadedChapter.serializer(), about)) }
                }
                set(key, DownloadState.Downloaded)
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (isCurrent(key)) set(key, null)
                throw e
            } catch (e: Exception) {
                if (isCurrent(key)) set(key, DownloadState.Failed(e))
            } finally {
                // A download cancelled and started again has a new job by now; that one stays.
                if (isCurrent(key)) jobs.remove(key)
            }
        }
    }

    private suspend fun isCurrent(key: String) = jobs[key] === kotlin.coroutines.coroutineContext[Job]

    fun cancel(ref: SourceChapterRef) {
        jobs[key(ref.serverId, ref.source, ref.chapterId)]?.cancel()
    }

    fun remove(ref: SourceChapterRef) {
        cancel(ref)
        localCopy(ref.serverId, ref.source, ref.chapterId)?.first?.delete()
        val key = key(ref.serverId, ref.source, ref.chapterId)
        File(root, "$key.json").delete()
        details.remove(key)
        set(key(ref.serverId, ref.source, ref.chapterId), null)
    }

    private suspend fun fetch(client: ChekClient, ref: SourceChapterRef, progress: (Float) -> Unit) {
        val content = client.sourceChapterContent(ref.source, ref.chapterId)
        val pages = content.pages
        val file = content.file
        val base = File(root, key(ref.serverId, ref.source, ref.chapterId))
        base.parentFile?.mkdirs()
        val name = hex(ref.chapterId)
        withContext(Dispatchers.IO) {
            when {
                content.format == "images" || (file == null && pages != null) -> {
                    val list = pages.orEmpty()
                    if (list.isEmpty()) throw ChekError.InvalidResponse
                    val target = File(base.parentFile, "$name.cbz")
                    val partial = File(base.parentFile, "$name.cbz.part")
                    ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                        list.forEachIndexed { index, page ->
                            coroutineContext.ensureActive()
                            val bytes = get(client, client.sourceImageUrl(page.url))
                            val extension = page.url.substringAfterLast('.', "jpg").substringBefore('?').take(4).lowercase()
                                .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "avif") } ?: "jpg"
                            // Stored, not deflated: images are compressed already.
                            val entry = ZipEntry("%04d.%s".format(index + 1, extension)).apply {
                                method = ZipEntry.STORED
                                size = bytes.size.toLong()
                                compressedSize = bytes.size.toLong()
                                crc = CRC32().apply { update(bytes) }.value
                            }
                            zip.putNextEntry(entry)
                            zip.write(bytes)
                            zip.closeEntry()
                            withContext(Dispatchers.Main) { progress((index + 1f) / list.size) }
                        }
                    }
                    // Removed while finishing: the copy mustn't appear after the person deleted it.
                    coroutineContext.ensureActive()
                    if (!partial.renameTo(target)) throw ChekError.InvalidResponse
                }
                file != null -> {
                    val format = if (content.format == "pdf" || file.mediaType.contains("pdf")) "pdf" else "epub"
                    val target = File(base.parentFile, "$name.$format")
                    val partial = File(base.parentFile, "$name.$format.part")
                    val request = client.request(client.sourceImageUrl(file.url)).get().build()
                    client.http.newCall(request).execute().use { response ->
                        client.check(response)
                        val body = response.body
                        val total = body.contentLength().takeIf { it > 0 } ?: file.size
                        body.byteStream().use { input ->
                            partial.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var copied = 0L
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    if (total != null && total > 0) {
                                        val fraction = (copied.toFloat() / total).coerceAtMost(1f)
                                        withContext(Dispatchers.Main) { progress(fraction) }
                                    }
                                }
                            }
                        }
                    }
                    // Removed while finishing: the copy mustn't appear after the person deleted it.
                    coroutineContext.ensureActive()
                    if (!partial.renameTo(target)) throw ChekError.InvalidResponse
                }
                else -> throw ChekError.InvalidResponse
            }
        }
    }

    private fun get(client: ChekClient, url: okhttp3.HttpUrl): ByteArray {
        val request = client.request(url).get().build()
        return client.http.newCall(request).execute().use { response ->
            client.check(response)
            response.body.bytes()
        }
    }

    private fun set(key: String, state: DownloadState?) {
        _states.value = if (state == null) _states.value - key else _states.value + (key to state)
    }

    /** What's on disk from earlier runs; half-finished files are dropped. */
    private fun scan(): Map<String, DownloadState> {
        if (!root.isDirectory) return emptyMap()
        val found = mutableMapOf<String, DownloadState>()
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            if (file.name.endsWith(".part")) { file.delete(); return@forEach }
            val relative = file.relativeTo(root).path.substringBeforeLast('.')
            if (file.extension == "json") {
                runCatching { ChekJson.decodeFromString<DownloadedChapter>(file.readText()) }.getOrNull()?.let { details[relative] = it }
            } else {
                found[relative] = DownloadState.Downloaded
            }
        }
        return found
    }

    /** The series of [source] on [server] with downloaded chapters, for a shelf that works offline. */
    fun downloadedSeries(server: String, source: String): List<SourceSeriesItem> {
        val states = _states.value
        return details.entries
            .filter { (key, about) -> about.serverId == server && about.source == source && states[key] == DownloadState.Downloaded }
            .map { it.value }
            .distinctBy { it.seriesId }
            .map { SourceSeriesItem(id = it.seriesId, title = it.seriesTitle, coverUrl = it.seriesCoverPath) }
    }

    /** Whether the device has a network that reaches the internet now. */
    fun isOnline(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        // Ids come from sites, so they're encoded rather than trusted as file names.
        private fun hex(text: String) = text.toByteArray().joinToString("") { "%02x".format(it) }
    }
}

val AppContainer.chapterDownloads: ChapterDownloads get() = single { ChapterDownloads(it.context, it.servers) }
