package page.chek.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import page.chek.app.data.StoreFiles
import page.chek.app.data.api.Locator
import page.chek.app.data.api.PublicationKind
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.SavedPosition
import page.chek.app.search.KindFilter
import page.chek.app.search.matching
import java.nio.file.Files
import java.util.Random
import java.util.concurrent.atomic.AtomicInteger

/**
 * The faster ways of ordering, searching and saving a large library give
 * exactly what the plain ways they replaced gave. Each plain way is kept
 * here as the answer to compare with.
 */
class BigLibraryTest {
    private val random = Random(7)
    private val words = listOf("Vol", "vol", "Dragon", "dragon", "The", "A", "Émile", "007", "7", "10", "2", "02", "", "x", "Z", "é", "٣", "100000000000000000000", "99999999999999999999")

    private fun title() = List(1 + random.nextInt(4)) { words[random.nextInt(words.size)] }
        .joinToString(if (random.nextBoolean()) " " else "")

    private fun books(count: Int) = List(count) { i ->
        Book(
            id = "b$i",
            title = title(),
            authors = if (random.nextInt(4) == 0) "" else title(),
            seriesTitle = if (random.nextBoolean()) title() else null,
            format = "epub",
            kind = PublicationKind.entries[random.nextInt(PublicationKind.entries.size)],
            // Few distinct dates, so ties are common and their order is checked too.
            addedAt = random.nextInt(50).toLong(),
            fileName = "book.epub",
        )
    }

    private fun positions(books: List<Book>) = books.filter { random.nextInt(3) == 0 }.associate {
        it.ref.storageKey to SavedPosition(Locator(href = ""), progression = if (random.nextBoolean()) 1.0 else 0.5, updatedAt = random.nextInt(50).toLong())
    }

    /** How numbers in titles were compared before: cut out, zeros trimmed, shorter first. Like the app's, it takes only 0 to 9 for numbers. */
    private val plainNaturalOrder = Comparator<String> { a, b ->
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca in '0'..'9' && cb in '0'..'9') {
                val si = i
                val sj = j
                while (i < a.length && a[i] in '0'..'9') i++
                while (j < b.length && b[j] in '0'..'9') j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return@Comparator na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return@Comparator c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return@Comparator c
                i++
                j++
            }
        }
        (a.length - i) - (b.length - j)
    }

    private fun plainArrange(books: List<Book>, positions: Map<String, SavedPosition>, options: LibraryOptions): List<Book> {
        val filtered = books.filter { book ->
            val status = ReadingStatus.of(positions[book.ref.storageKey])
            when (options.filter) {
                LibraryFilter.All -> true
                LibraryFilter.Finished -> status == ReadingStatus.Finished
                LibraryFilter.Books -> book.kind != PublicationKind.Comic
                LibraryFilter.Comics -> book.kind == PublicationKind.Comic
            }
        }
        val byTitle = compareBy<Book, String>(plainNaturalOrder) { it.title }
        return when (options.sort) {
            LibrarySort.Recent -> filtered.sortedByDescending { positions[it.ref.storageKey]?.updatedAt ?: it.addedAt }
            LibrarySort.Title -> filtered.sortedWith(byTitle)
            LibrarySort.Author -> filtered.sortedWith(compareBy<Book, String>(plainNaturalOrder) { it.authors.ifEmpty { "\uFFFF" } }.then(byTitle))
            LibrarySort.Added -> filtered.sortedByDescending { it.addedAt }
        }
    }

    private fun plainMatching(books: List<Book>, query: String, filter: KindFilter): List<Book> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return books.filter { book ->
            filter.matches(book.kind) && words.all { word ->
                book.title.contains(word, ignoreCase = true) ||
                    book.authors.contains(word, ignoreCase = true) ||
                    book.seriesTitle?.contains(word, ignoreCase = true) == true
            }
        }.sortedBy { it.title.lowercase() }.take(50)
    }

    @Test
    fun naturalOrderComparesAsBefore() {
        repeat(20_000) {
            val a = title()
            val b = title()
            assertEquals("\"$a\" against \"$b\"", Integer.signum(plainNaturalOrder.compare(a, b)), Integer.signum(NaturalOrder.compare(a, b)))
        }
    }

    /** Titles with other scripts' digits once sorted in a circle, and sorting a library holding them threw. */
    @Test
    fun otherScriptsDigitsSortWithoutACircle() {
        val titles = listOf("進撃９", "進撃10", "進撃の巨人")
        val (a, b, c) = titles
        val circle = NaturalOrder.compare(a, b) < 0 && NaturalOrder.compare(b, c) < 0 && NaturalOrder.compare(c, a) < 0
        assertTrue("each sorts before the next", !circle)
        val scripts = listOf("進撃", "９", "10", "の巨人", "٣", "2", "x", "０", "007", " ")
        repeat(2_000) {
            val books = List(200) { i ->
                Book(id = "b$i", title = List(1 + random.nextInt(3)) { scripts[random.nextInt(scripts.size)] }.joinToString(""), format = "cbz", kind = PublicationKind.Comic, fileName = "book.cbz")
            }
            // Throws "Comparison method violates its general contract" when the order isn't one.
            arrange(books, emptyMap(), LibraryOptions(sort = LibrarySort.Title))
            arrange(books.map { it.copy(authors = it.title) }, emptyMap(), LibraryOptions(sort = LibrarySort.Author))
        }
    }

    @Test
    fun arrangingGivesTheSameBooksInTheSameOrder() {
        repeat(20) {
            val books = books(400)
            val positions = positions(books)
            for (sort in LibrarySort.entries) for (filter in LibraryFilter.entries) {
                val options = LibraryOptions(sort = sort, filter = filter)
                assertEquals("$sort, $filter", plainArrange(books, positions, options).map { it.id }, arrange(books, positions, options).map { it.id })
            }
        }
    }

    @Test
    fun searchFindsTheSameBooksInTheSameOrder() {
        val books = books(3_000)
        for (query in listOf("dragon", "DRAGON vol", "a", "é", "7", "  the   dragon ", "nothing here", "")) for (filter in KindFilter.entries) {
            assertEquals("\"$query\", $filter", plainMatching(books, query, filter).map { it.id }, matching(books, query, filter).map { it.id })
        }
    }

    @Test
    fun savingAndRemovingManyPlacesMatchesOneAtATime() {
        val folder = Files.createTempDirectory("chek-places").toFile()
        try {
            val books = books(300)
            val first = positions(books)
            val second = positions(books)
            val gone = books.filter { random.nextBoolean() }.map { it.ref.storageKey } + "local/never-there"

            val oneAtATime = ProgressStore(folder.resolve("one.json"))
            first.forEach { (key, position) -> oneAtATime.save(key, position) }
            second.forEach { (key, position) -> oneAtATime.save(key, position) }
            gone.forEach { oneAtATime.remove(it) }

            val together = ProgressStore(folder.resolve("together.json"))
            together.saveAll(first)
            together.saveAll(second)
            together.removeAll(gone)
            together.saveAll(emptyMap())
            together.removeAll(emptyList())

            assertEquals(oneAtATime.positions.value, together.positions.value)
            // And what's on disk is what's in memory, read back by a new store.
            StoreFiles.flush()
            assertEquals(together.positions.value, ProgressStore(folder.resolve("together.json")).positions.value)
            assertEquals(oneAtATime.positions.value, ProgressStore(folder.resolve("one.json")).positions.value)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun aBurstOfWritesLandsTheLastValueInFewWrites() {
        val folder = Files.createTempDirectory("chek-writes").toFile()
        try {
            val file = folder.resolve("value.txt")
            val other = folder.resolve("other.txt")
            val value = AtomicInteger()
            val writes = AtomicInteger()
            repeat(5_000) { i ->
                value.set(i)
                StoreFiles.writeLater(file) { writes.incrementAndGet(); value.get().toString() }
                // Another file's writes in between never stand in for this one's.
                if (i % 1_000 == 0) StoreFiles.writeLater(other) { "other $i" }
            }
            StoreFiles.flush()
            assertEquals("4999", file.readText())
            assertEquals("other 4000", other.readText())
            assertTrue("${writes.get()} writes", writes.get() in 1..4_999)

            // A write on its own still lands.
            value.set(-1)
            StoreFiles.writeLater(file) { value.get().toString() }
            StoreFiles.flush()
            assertEquals("-1", file.readText())
        } finally {
            folder.deleteRecursively()
        }
    }
}
