package page.chek.app.library

import page.chek.app.data.api.PublicationKind

/** How the library is ordered. */
enum class LibrarySort(val title: String) {
    Recent("Recent"), Title("Title"), Author("Author"), Added("Date Added"),
}

/** Which kinds of publication the library shows. */
enum class LibraryFilter(val title: String, val navigationTitle: String) {
    All("All", "Library"),
    Books("Books", "Books"),
    Comics("Comics", "Comics"),
    Finished("Finished", "Finished");

    val kind: PublicationKind?
        get() = when (this) {
            Books -> PublicationKind.Book
            Comics -> PublicationKind.Comic
            All, Finished -> null
        }

    /** Whether a book that was just added shows under this filter. */
    fun showsNew(book: Book): Boolean = when (this) {
        All -> true
        Finished -> false
        // Books here means anything read as text: EPUB, PDF and plain text.
        Books -> book.kind != PublicationKind.Comic
        Comics -> book.kind == PublicationKind.Comic
    }
}

/** Covers in a grid, or rows in a list. */
enum class LibraryLayout { Grid, List }

data class LibraryOptions(
    val sort: LibrarySort = LibrarySort.Recent,
    val filter: LibraryFilter = LibraryFilter.All,
    val layout: LibraryLayout = LibraryLayout.Grid,
)

/** Compares strings the way people read numbers: "2" before "10". */
object NaturalOrder : Comparator<String> {
    // Only 0 to 9 count as numbers. Other scripts' digits, such as "９" or
    // "٣", compare as letters: taking them for numbers by length while
    // letters compare by code let three titles each sort before the next
    // in a circle, and sorting such a library threw.
    private fun isDigit(c: Char) = c in '0'..'9'

    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (isDigit(ca) && isDigit(cb)) {
                // Compared in place, without cutting the numbers out as new
                // strings: sorting a large library compares many thousands.
                var si = i
                var sj = j
                while (i < a.length && isDigit(a[i])) i++
                while (j < b.length && isDigit(b[j])) j++
                while (si < i && a[si] == '0') si++
                while (sj < j && b[sj] == '0') sj++
                // Without leading zeros, the longer number is the larger.
                if (i - si != j - sj) return (i - si) - (j - sj)
                while (si < i) {
                    val c = a[si].compareTo(b[sj])
                    if (c != 0) return c
                    si++
                    sj++
                }
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
