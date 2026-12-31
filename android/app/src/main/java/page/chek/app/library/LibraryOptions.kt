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
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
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
