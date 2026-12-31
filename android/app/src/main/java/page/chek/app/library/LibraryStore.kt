package page.chek.app.library

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import page.chek.app.AppContainer
import page.chek.app.data.StoreFiles
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.Locator
import page.chek.app.incomingFiles
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import java.io.File
import java.util.UUID

/** A file that couldn't be added to the library, and why. */
data class ImportFailure(val fileName: String, val title: String, val recovery: String?)

/**
 * Owns every change to the on-device library: importing, removing and
 * marking books. Screens read [books] and come here to change them.
 */
class LibraryStore(private val app: AppContainer) {
    private val context: Context = app.context
    private val progress: ProgressStore get() = app.progress
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeLock = Mutex()

    /** Where each book's folder lives. */
    val root: File = File(context.filesDir, "books").apply { mkdirs() }
    private val file = File(context.filesDir, "library.json")
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    private val _books = MutableStateFlow(load())
    val books: StateFlow<List<Book>> = _books.asStateFlow()

    /** Files being added, by an id of their own, so the add button can spin. */
    private val _imports = MutableStateFlow<Map<String, String>>(emptyMap())
    val imports: StateFlow<Map<String, String>> = _imports.asStateFlow()

    /** Files that couldn't be added since they were last shown. */
    private val _failures = MutableStateFlow<List<ImportFailure>>(emptyList())
    val failures: StateFlow<List<ImportFailure>> = _failures.asStateFlow()

    private val _options = MutableStateFlow(
        LibraryOptions(
            sort = runCatching { LibrarySort.valueOf(prefs.getString("sort", null)!!) }.getOrDefault(LibrarySort.Recent),
            filter = runCatching { LibraryFilter.valueOf(prefs.getString("filter", null)!!) }.getOrDefault(LibraryFilter.All),
            layout = runCatching { LibraryLayout.valueOf(prefs.getString("layout", null)!!) }.getOrDefault(LibraryLayout.Grid),
        )
    )
    val options: StateFlow<LibraryOptions> = _options.asStateFlow()

    init {
        // Files shared to Chek from other apps arrive here whatever screen is up.
        scope.launch {
            app.incomingFiles.collect { uris ->
                if (uris.isNotEmpty()) {
                    app.incomingFiles.value = emptyList()
                    importBooks(uris)
                }
            }
        }
    }

    fun setOptions(change: (LibraryOptions) -> LibraryOptions) {
        val new = change(_options.value)
        _options.value = new
        prefs.edit().putString("sort", new.sort.name).putString("filter", new.filter.name)
            .putString("layout", new.layout.name).apply()
    }

    /** Copies each file into the library. Files that can't be read leave nothing behind. */
    fun importBooks(uris: List<Uri>) {
        for (uri in uris) {
            val job = UUID.randomUUID().toString()
            _imports.update { it + (job to (uri.lastPathSegment ?: "")) }
            scope.launch {
                try {
                    val book = withContext(Dispatchers.IO) { BookImporter.import(context, uri, root) }
                    writeLock.withLock { save(_books.value + book) }
                } catch (e: ImportException) {
                    _failures.update { it + ImportFailure(fileNameOf(uri), e.title, e.recovery) }
                } finally {
                    _imports.update { it - job }
                }
            }
        }
    }

    fun dismissFailures() {
        _failures.value = emptyList()
    }

    fun book(id: String): Book? = _books.value.firstOrNull { it.id == id }

    fun remove(books: Collection<Book>) {
        val ids = books.map { it.id }.toSet()
        scope.launch {
            writeLock.withLock { save(_books.value.filterNot { it.id in ids }) }
            progress.removeAll(ids.map { "local/$it" })
            withContext(Dispatchers.IO) {
                // The library stops listing a book before its file goes, so a crash between the two never lists a book that's gone.
                StoreFiles.flush()
                ids.forEach { File(root, it).deleteRecursively() }
            }
        }
    }

    fun markFinished(books: Collection<Book>) {
        progress.saveAll(books.associate { book ->
            val key = book.ref.storageKey
            key to SavedPosition(locator = progress.position(key)?.locator ?: Locator(href = ""), progression = 1.0, title = book.title)
        })
    }

    /** Clears the book's place, so it reads as new. */
    fun markUnread(books: Collection<Book>) {
        progress.removeAll(books.map { it.ref.storageKey })
    }

    fun readingItem(book: Book) = book.readingItem(root, progress.position(book.ref.storageKey))

    /** The space the library's files take. */
    suspend fun size(): Long = withContext(Dispatchers.IO) { root.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    private fun fileNameOf(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "File"

    private fun load(): List<Book> = runCatching {
        ChekJson.decodeFromString<StoredLibrary>(file.readText()).books
    }.getOrDefault(emptyList())

    private fun save(books: List<Book>) {
        _books.value = books
        // Turning the whole library into text grows with the library, so it
        // happens on the store thread, never the main one, and books added
        // in a burst share a write. StoreFiles writes beside and renames, so
        // a crash mid-write never loses the library.
        StoreFiles.writeLater(file) { ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = _books.value)) }
    }
}

val AppContainer.library: LibraryStore get() = single { LibraryStore(it) }
