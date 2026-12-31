package page.chek.app.reader

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.data.StoreFiles
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.Locator
import java.io.File

/** Where someone is in one publication, kept on this device. */
@Serializable
data class SavedPosition(
    val locator: Locator,
    /** 0 to 1 through the whole publication. */
    val progression: Double,
    val updatedAt: Long = System.currentTimeMillis(),
    /** The server revision this position was saved over, for server publications. */
    val revision: Long? = null,
    /**
     * Whether the server has yet to take this place, for server
     * publications: it was read offline, or its save was never answered.
     */
    val unsent: Boolean = false,
    val title: String? = null,
    /** For a site chapter, its series and chapter, so Continue Reading can show and reopen it. */
    val chapter: SourceChapterRef? = null,
)

/** This place once the server holds [locator] at [revision]; see [ProgressStore.noteSent]. */
fun SavedPosition.sent(locator: Locator, revision: Long): SavedPosition = copy(
    revision = maxOf(this.revision ?: 0, revision),
    unsent = unsent && this.locator != locator,
)

@Serializable
private data class StoredPositions(val version: Int = 1, val positions: Map<String, SavedPosition> = emptyMap())

/**
 * Owns every reading position on this device, keyed by
 * [PublicationRef.storageKey]. The reader writes here as pages turn; the
 * library, Home and server screens read it for statuses. Server
 * positions are also sent to the server by the reader.
 */
class ProgressStore(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "positions.json"))

    private val _positions = MutableStateFlow(
        runCatching { ChekJson.decodeFromString<StoredPositions>(file.readText()).positions }.getOrDefault(emptyMap())
    )
    val positions: StateFlow<Map<String, SavedPosition>> = _positions.asStateFlow()

    fun position(key: String): SavedPosition? = _positions.value[key]

    fun save(key: String, position: SavedPosition) {
        _positions.update { it + (key to position) }
        persist()
    }

    /**
     * Records that the server holds [locator] at [revision]. The place kept
     * here builds on that revision from now on, so the next open doesn't
     * take this device's own save for another device's. It stops waiting
     * to be sent unless the reader has moved on since.
     */
    fun noteSent(key: String, locator: Locator, revision: Long) {
        var changed = false
        _positions.update { all ->
            val saved = all[key] ?: return@update all
            val next = saved.sent(locator, revision)
            changed = next != saved
            if (changed) all + (key to next) else all
        }
        if (changed) persist()
    }

    fun remove(key: String) {
        _positions.update { it - key }
        persist()
    }

    /** Saves many places at once, as marking a selection finished does. */
    fun saveAll(positions: Map<String, SavedPosition>) {
        if (positions.isEmpty()) return
        // One new map and one write, not one of each per place: each copies every place kept.
        _positions.update { it + positions }
        persist()
    }

    /** Forgets many places at once. */
    fun removeAll(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val gone = keys.toSet()
        _positions.update { all -> all.filterKeys { it !in gone } }
        persist()
    }

    // Saves come from the reader, background checks and the server sync at
    // once, so each change is applied atomically and written off the main thread.
    private fun persist() {
        StoreFiles.writeLater(file) { ChekJson.encodeToString(StoredPositions.serializer(), StoredPositions(positions = _positions.value)) }
    }
}

val AppContainer.progress: ProgressStore get() = single { ProgressStore(it.context) }

/** How far through something is, for badges and progress bars. */
sealed interface ReadingStatus {
    data object New : ReadingStatus
    data class InProgress(val fraction: Double) : ReadingStatus
    data object Finished : ReadingStatus

    companion object {
        fun of(position: SavedPosition?): ReadingStatus = when {
            position == null -> New
            position.progression >= 0.99 -> Finished
            else -> InProgress(position.progression)
        }
    }
}
