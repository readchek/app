package page.chek.app.library

import androidx.annotation.StringRes
import page.chek.app.R
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Why a file couldn't be added, as the words the result shows. */
enum class ImportProblem(@param:StringRes val title: Int, @param:StringRes val recovery: Int) {
    CantOpen(R.string.import_cant_open, R.string.import_cant_open_recovery),
    Empty(R.string.import_empty, R.string.import_empty_recovery),
    Unsupported(R.string.import_unsupported, R.string.import_unsupported_recovery),
    DamagedBook(R.string.import_damaged_book, R.string.import_damaged_book_recovery),
    DamagedComic(R.string.import_damaged_comic, R.string.import_damaged_comic_recovery),
    NoPages(R.string.import_no_pages, R.string.import_no_pages_recovery),
    NoSpace(R.string.import_no_space, R.string.import_no_space_recovery),
    Other(R.string.import_failed, R.string.import_failed_recovery),
}

/** Thrown for a file that couldn't be added. Nothing of it is left behind. */
class ImportException(val problem: ImportProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/**
 * The file work around an import that needs no Android: copying, telling
 * whether a book is already here, and clearing up after an import that
 * was cut off.
 */
internal object ImportFiles {
    /** The name a file has in its folder until its format is known. */
    const val INCOMING = "incoming"

    /** Reads all of [input], or nothing when it holds more than [max] bytes. */
    fun readCapped(input: InputStream, max: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            // An archive can claim a small size for an entry that unpacks to gigabytes.
            if (total > max) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** Reads until [buffer] is full or [input] ends, and says how much it read. `readNBytes` does this only from Android 13. */
    private fun fill(buffer: ByteArray, input: InputStream): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    /** Whether the two files hold the same bytes. */
    fun sameContent(first: File, second: File): Boolean {
        if (first.length() != second.length()) return false
        first.inputStream().buffered().use { a ->
            second.inputStream().buffered().use { b ->
                val one = ByteArray(64 * 1024)
                val other = ByteArray(64 * 1024)
                while (true) {
                    val read = fill(one, a)
                    if (read != fill(other, b)) return false
                    if (read == 0) return true
                    if (!one.contentEquals(other)) return false
                }
            }
        }
    }

    /**
     * The book in the library whose file is [file], byte for byte, if there
     * is one. Only books of the same size are read, so this costs nothing
     * for a file that's new.
     */
    fun duplicateOf(file: File, books: List<Book>, root: File): Book? {
        val size = file.length()
        return books.firstOrNull { book ->
            val existing = book.file(root)
            // The size on record can be stale; the file's own size decides.
            existing.length() == size && runCatching { sameContent(file, existing) }.getOrDefault(false)
        }
    }

    /**
     * Removes what an import left behind when the app was closed partway:
     * everything in [staging], where files are copied before they become
     * books. A book's own folder is never cleared, even when the list of
     * books doesn't name it: a list that was lost and started again names
     * none of the books from before, and their files are all that's left.
     */
    fun clearInterrupted(staging: File) {
        staging.listFiles()?.forEach { it.deleteRecursively() }
    }

    /** What to tell someone about a failure nobody planned for. */
    fun problemOf(error: Throwable): ImportProblem {
        var cause: Throwable? = error
        // An exception can be its own cause, so stop after a few.
        repeat(8) {
            val current = cause ?: return ImportProblem.Other
            if (current is ImportException) return current.problem
            val text = current.message.orEmpty()
            if (current is IOException && ("ENOSPC" in text || "No space left" in text || "EDQUOT" in text)) {
                return ImportProblem.NoSpace
            }
            cause = current.cause
        }
        return ImportProblem.Other
    }
}

/** How one file's import ended, other than by failing. */
internal sealed interface ImportOutcome {
    data class Added(val book: Book) : ImportOutcome

    /** The same file was added before. [book] is the one already here, untouched. */
    data class AlreadyHere(val book: Book) : ImportOutcome
}

/** A file that couldn't be added to the library, and why, in the words shown. */
data class ImportFailure(val fileName: String, val title: String, val recovery: String?)

/** What became of every file added since the result was last shown. */
data class ImportReport(
    val added: Int = 0,
    /** The names of files that were already in the library. */
    val alreadyHere: List<String> = emptyList(),
    val failures: List<ImportFailure> = emptyList(),
) {
    /** Books that were simply added need no message; the library shows them. */
    val needsShowing: Boolean get() = alreadyHere.isNotEmpty() || failures.isNotEmpty()
}
