package page.chek.app.library

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import java.io.File
import java.io.IOException
import java.util.UUID

/** How long the result waits for the next file to finish before it's shown without the rest. */
private const val REPORT_PATIENCE_MS = 3000L

/**
 * Owns every change to the on-device library: importing, removing and
 * marking books. Screens read [books] and come here to change them.
 */
class LibraryStore(private val app: AppContainer) {
    private val context: Context = app.context
    private val progress: ProgressStore get() = app.progress
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeLock = Mutex()
    /** Files become books one at a time, so each sees the books added before it. */
    private val importLock = Mutex()

    /** Where each book's folder lives. */
    val root: File = File(context.filesDir, "books").apply { mkdirs() }
    /** Where a file is copied and checked before its folder moves into [root]. */
    private val staging: File = File(context.filesDir, "importing").apply { mkdirs() }
    private val file = File(context.filesDir, "library.json")
    /**
     * Whether the list of books was there and could be read. Only then is a
     * folder the list doesn't name taken for a leftover and cleared.
     */
    private var listRead = false
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    private val _books = MutableStateFlow(load())
    val books: StateFlow<List<Book>> = _books.asStateFlow()

    /** Files being added, by an id of their own, so the add button can spin. */
    private val _imports = MutableStateFlow<Map<String, String>>(emptyMap())
    val imports: StateFlow<Map<String, String>> = _imports.asStateFlow()

    /** What became of the files added since the result was last shown. */
    private val _report = MutableStateFlow(ImportReport())
    val report: StateFlow<ImportReport> = _report.asStateFlow()

    /** Whether [report] is up. While it is, files that finish are added to it. */
    private val _reportShown = MutableStateFlow(false)
    val reportShown: StateFlow<Boolean> = _reportShown.asStateFlow()
    private var showing: Job? = null

    private val _options = MutableStateFlow(
        LibraryOptions(
            sort = runCatching { LibrarySort.valueOf(prefs.getString("sort", null)!!) }.getOrDefault(LibrarySort.Recent),
            filter = runCatching { LibraryFilter.valueOf(prefs.getString("filter", null)!!) }.getOrDefault(LibraryFilter.All),
            layout = runCatching { LibraryLayout.valueOf(prefs.getString("layout", null)!!) }.getOrDefault(LibraryLayout.Grid),
        )
    )
    val options: StateFlow<LibraryOptions> = _options.asStateFlow()

    /**
     * Clears what an import left behind when the app was closed partway: a
     * half-copied file, or a folder no book owns. Imports wait for it, so
     * it never takes a file that's just arriving for a leftover.
     */
    private val cleared = scope.launch {
        val ids = if (listRead) _books.value.map { it.id }.toSet() else null
        withContext(Dispatchers.IO) {
            try {
                ImportFiles.clearInterrupted(staging, root, ids)
            } catch (e: Exception) {
                // Leftovers only take space; they're cleared at the next start.
            }
        }
    }

    fun setOptions(change: (LibraryOptions) -> LibraryOptions) {
        val new = change(_options.value)
        _options.value = new
        prefs.edit().putString("sort", new.sort.name).putString("filter", new.filter.name)
            .putString("layout", new.layout.name).apply()
    }

    /**
     * Copies each file into the library. A file that can't be read leaves
     * nothing behind and doesn't stop the rest, and one that's already here
     * isn't added twice. [report] says what became of each.
     *
     * Every file is fetched at once, since that is the step that waits on
     * the app or service it comes from, and one that stalls there must not
     * hold back the others. They become books one at a time, so each sees
     * the books added before it and only one cover is in memory.
     */
    fun importBooks(uris: List<Uri>) {
        for (uri in uris) {
            val job = UUID.randomUUID().toString()
            _imports.update { it + (job to (uri.lastPathSegment ?: "")) }
            scope.launch {
                try {
                    import(uri)
                } finally {
                    _imports.update { it - job }
                    showReport()
                }
            }
        }
    }

    private suspend fun import(uri: Uri) {
        cleared.join()
        val name = withContext(Dispatchers.IO) { BookImporter.displayName(context, uri) }
        try {
            val staged = withContext(Dispatchers.IO) { BookImporter.stage(context, uri, name, staging) }
            importLock.withLock {
                when (val outcome = withContext(Dispatchers.IO) { BookImporter.finish(staged, root, _books.value) }) {
                    is ImportOutcome.Added -> {
                        try {
                            writeLock.withLock { saveAdded(outcome.book) }
                        } catch (e: IOException) {
                            // Not on the list, so not a book: its folder goes too.
                            withContext(Dispatchers.IO) { File(root, outcome.book.id).deleteRecursively() }
                            throw ImportException(ImportFiles.problemOf(e), e)
                        }
                        // A new book the filter hides would look like nothing was added.
                        if (!_options.value.filter.showsNew(outcome.book)) setOptions { it.copy(filter = LibraryFilter.All) }
                        _report.update { it.copy(added = it.added + 1) }
                    }
                    is ImportOutcome.AlreadyHere -> _report.update { it.copy(alreadyHere = it.alreadyHere + name) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Whatever went wrong, this file is named and the others still get their turn.
            val problem = ImportFiles.problemOf(e)
            val failure = ImportFailure(name, context.getString(problem.title), context.getString(problem.recovery))
            _report.update { it.copy(failures = it.failures + failure) }
        }
    }

    /**
     * Shows [report] once every file is done, or once none has finished for
     * a while, so a file stalled where it comes from doesn't hold back
     * what's known about the rest. Counted afresh each time a file finishes.
     */
    private fun showReport() {
        showing?.cancel()
        val report = _report.value
        if (!report.needsShowing) {
            // Books that were simply added need no message, and aren't counted in a later one.
            if (_imports.value.isEmpty()) _report.value = ImportReport()
            return
        }
        showing = scope.launch {
            if (_imports.value.isNotEmpty()) delay(REPORT_PATIENCE_MS)
            _reportShown.value = true
        }
    }

    fun dismissReport() {
        _reportShown.value = false
        _report.value = ImportReport()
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

    private fun load(): List<Book> {
        if (!file.exists()) return emptyList()
        return try {
            ChekJson.decodeFromString<StoredLibrary>(file.readText()).books.also { listRead = true }
        } catch (e: Exception) {
            // The next save writes a new list over this one. Keep what was
            // there, since it's the only record of the books on the device.
            try {
                file.copyTo(File(file.parentFile, "library.json.unreadable"), overwrite = false)
            } catch (e: Exception) {
                // An earlier copy is already kept, or there's no room for one.
            }
            emptyList()
        }
    }

    /** Shows the list and writes it soon after, as every other change does. A write that fails is tried again with the next change. */
    private fun save(books: List<Book>) {
        _books.value = books
        // Turning the whole library into text grows with the library, so it
        // happens on the store thread, never the main one, and books added
        // in a burst share a write. StoreFiles writes beside and renames, so
        // a crash mid-write never loses the library.
        StoreFiles.writeLater(file) { ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = _books.value)) }
    }

    /**
     * Adds an imported book to the list and waits until the list is
     * written. A book that's only in memory would be lost at the next
     * start, and its folder cleared as a leftover, so an import isn't
     * called done before this. Throws when the list can't be written, and
     * the book is off the list again.
     */
    private suspend fun saveAdded(book: Book) {
        _books.value = _books.value + book
        try {
            withContext(Dispatchers.IO) {
                StoreFiles.write(file, ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = _books.value)))
            }
        } catch (e: IOException) {
            save(_books.value.filterNot { it.id == book.id })
            throw e
        }
    }
}

val AppContainer.library: LibraryStore get() = single { LibraryStore(it) }
