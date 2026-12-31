package page.chek.app.library

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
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
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.Locator
import page.chek.app.incomingFiles
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Owns every change to the on-device library: importing, removing and
 * marking books. Screens read [books] and come here to change them.
 */
class LibraryStore(private val app: AppContainer) {
    private val context: Context = app.context
    private val progress: ProgressStore get() = app.progress
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeLock = Mutex()
    /** Files are added one at a time, so each sees the books added before it. */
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

    private val _options = MutableStateFlow(
        LibraryOptions(
            sort = runCatching { LibrarySort.valueOf(prefs.getString("sort", null)!!) }.getOrDefault(LibrarySort.Recent),
            filter = runCatching { LibraryFilter.valueOf(prefs.getString("filter", null)!!) }.getOrDefault(LibraryFilter.All),
            layout = runCatching { LibraryLayout.valueOf(prefs.getString("layout", null)!!) }.getOrDefault(LibraryLayout.Grid),
        )
    )
    val options: StateFlow<LibraryOptions> = _options.asStateFlow()

    init {
        // An import the app was closed in the middle of left a half-copied
        // file behind. This takes the lock before any import can.
        scope.launch {
            importLock.withLock {
                val ids = if (listRead) _books.value.map { it.id }.toSet() else null
                withContext(Dispatchers.IO) {
                    try {
                        ImportFiles.clearInterrupted(staging, root, ids)
                    } catch (e: Exception) {
                        // Leftovers only take space; they're cleared at the next start.
                    }
                }
            }
        }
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

    /**
     * Copies each file into the library, one after another. A file that
     * can't be read leaves nothing behind and doesn't stop the rest, and one
     * that's already here isn't added twice. [report] says what became of each.
     */
    fun importBooks(uris: List<Uri>) {
        val jobs = uris.map { UUID.randomUUID().toString() to it }
        _imports.update { imports -> imports + jobs.map { (job, uri) -> job to (uri.lastPathSegment ?: "") } }
        scope.launch {
            for ((job, uri) in jobs) {
                try {
                    importLock.withLock { import(uri) }
                } finally {
                    _imports.update { it - job }
                }
            }
        }
    }

    private suspend fun import(uri: Uri) {
        val name = withContext(Dispatchers.IO) { BookImporter.displayName(context, uri) }
        try {
            val outcome = withContext(Dispatchers.IO) { BookImporter.import(context, uri, name, root, staging, _books.value) }
            when (outcome) {
                is ImportOutcome.Added -> {
                    try {
                        writeLock.withLock { save(_books.value + outcome.book) }
                    } catch (e: IOException) {
                        // Not on the list, so not a book: its folder goes too.
                        withContext(Dispatchers.IO) { File(root, outcome.book.id).deleteRecursively() }
                        throw ImportException(ImportFiles.problemOf(e), e)
                    }
                    _report.update { it.copy(added = it.added + 1) }
                }
                is ImportOutcome.AlreadyHere -> _report.update { it.copy(alreadyHere = it.alreadyHere + name) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Whatever went wrong, this file is named and the next one still gets its turn.
            _report.update { it.copy(failures = it.failures + ImportFailure(name, ImportFiles.problemOf(e))) }
        }
    }

    fun dismissReport() {
        _report.value = ImportReport()
    }

    fun book(id: String): Book? = _books.value.firstOrNull { it.id == id }

    fun remove(books: Collection<Book>) {
        val ids = books.map { it.id }.toSet()
        scope.launch {
            // With no space left the list can't be written, and removing
            // books is how space is made: they go all the same, and the
            // list is written again once their files are gone.
            val saved = writeLock.withLock {
                val kept = _books.value.filterNot { it.id in ids }
                try {
                    save(kept)
                    true
                } catch (e: IOException) {
                    _books.value = kept
                    false
                }
            }
            for (id in ids) progress.remove("local/$id")
            withContext(Dispatchers.IO) { ids.forEach { File(root, it).deleteRecursively() } }
            if (!saved) {
                writeLock.withLock {
                    try {
                        save(_books.value)
                    } catch (e: IOException) {
                        // Still in memory, and written with the next change.
                    }
                }
            }
        }
    }

    fun markFinished(books: Collection<Book>) {
        for (book in books) {
            val key = book.ref.storageKey
            val existing = progress.position(key)
            progress.save(key, SavedPosition(locator = existing?.locator ?: Locator(href = ""), progression = 1.0, title = book.title))
        }
    }

    /** Clears the book's place, so it reads as new. */
    fun markUnread(books: Collection<Book>) {
        for (book in books) progress.remove(book.ref.storageKey)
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

    /** Writes the list, then shows it. Throws when it can't be written, and the books shown stay as they were. */
    private suspend fun save(books: List<Book>) {
        val text = ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = books))
        withContext(Dispatchers.IO) {
            // Written beside and renamed, so a crash mid-write never loses the library.
            val temp = File(file.parentFile, "library.json.tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) throw IOException("couldn't replace library.json")
        }
        _books.value = books
    }
}

val AppContainer.library: LibraryStore get() = single { LibraryStore(it) }
