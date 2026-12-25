package page.chek.app.shared

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekJson
import page.chek.app.data.servers.ServerStore
import java.io.File

/** Whether a server publication is kept on this device. */
sealed interface DownloadState {
    data object None : DownloadState
    data object Downloading : DownloadState
    data object Downloaded : DownloadState
    data class Failed(val error: Throwable) : DownloadState
}

/**
 * Owns the publications kept on this device for reading offline, each in
 * `files/downloads/<account>/<publication>.<format>`. A file is written
 * under a temporary name first, so a half-finished download is never
 * opened as a whole one.
 */
class DownloadStore(context: Context, private val servers: ServerStore) {
    private val root = File(context.filesDir, "downloads")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _states = MutableStateFlow(scan())
    /** Keyed by [key]; missing means not downloaded. */
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    fun state(account: String, publication: Long): DownloadState = _states.value[key(account, publication)] ?: DownloadState.None

    /** The kept file, if the publication is downloaded. */
    fun file(account: String, publication: Long): File? =
        File(root, account).listFiles()?.firstOrNull { it.nameWithoutExtension == publication.toString() && !it.name.endsWith(".part") }

    fun download(account: String, publication: ChekApi.PublicationSummary) {
        val key = key(account, publication.id)
        if (_states.value[key] == DownloadState.Downloading || _states.value[key] == DownloadState.Downloaded) return
        set(key, DownloadState.Downloading)
        scope.launch {
            try {
                val client = servers.client(account) ?: error("No such library")
                val dir = File(root, account).apply { mkdirs() }
                val part = File(dir, "${publication.id}.${publication.format.lowercase()}.part")
                client.execute(client.request(client.fileUrl(publication.id)).get().build()).use { response ->
                    client.check(response)
                    part.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                }
                part.renameTo(File(dir, "${publication.id}.${publication.format.lowercase()}"))
                // What it is, so a Downloaded shelf can show it without the server.
                File(dir, "meta").apply { mkdirs() }.resolve("${publication.id}.json")
                    .writeText(ChekJson.encodeToString(ChekApi.PublicationSummary.serializer(), publication))
                set(key, DownloadState.Downloaded)
            } catch (e: Throwable) {
                set(key, DownloadState.Failed(e))
            }
        }
    }

    /** The publications kept for [account], newest first, as they were when downloaded. */
    suspend fun kept(account: String): List<ChekApi.PublicationSummary> = withContext(Dispatchers.IO) {
        val dir = File(root, account)
        (File(dir, "meta").listFiles() ?: emptyArray())
            .filter { meta -> file(account, meta.nameWithoutExtension.toLongOrNull() ?: -1) != null }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { runCatching { ChekJson.decodeFromString(ChekApi.PublicationSummary.serializer(), it.readText()) }.getOrNull() }
    }

    suspend fun remove(account: String, publication: Long) {
        withContext(Dispatchers.IO) {
            file(account, publication)?.delete()
            File(root, "$account/meta/$publication.json").delete()
        }
        _states.value = _states.value - key(account, publication)
    }

    /** Deletes everything kept for a library, when it's removed. */
    suspend fun removeAll(account: String) {
        withContext(Dispatchers.IO) { File(root, account).deleteRecursively() }
        _states.value = _states.value.filterKeys { !it.startsWith("$account/") }
    }

    /** Deletes every download from every library. */
    suspend fun removeEverything() {
        withContext(Dispatchers.IO) { root.deleteRecursively() }
        _states.value = _states.value.filterValues { it == DownloadState.Downloading }
    }

    /** How much the downloads take on the device. */
    suspend fun size(): Long = withContext(Dispatchers.IO) { root.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    private fun set(key: String, state: DownloadState) {
        _states.value = _states.value + (key to state)
    }

    private fun scan(): Map<String, DownloadState> = buildMap {
        root.listFiles()?.forEach { dir ->
            dir.listFiles()?.filter { it.isFile }?.forEach { file ->
                if (file.name.endsWith(".part")) file.delete()
                else file.nameWithoutExtension.toLongOrNull()?.let { put(key(dir.name, it), DownloadState.Downloaded) }
            }
        }
    }

    companion object {
        fun key(account: String, publication: Long) = "$account/$publication"
    }
}

val AppContainer.downloads: DownloadStore get() = single { DownloadStore(it.context, it.servers) }
