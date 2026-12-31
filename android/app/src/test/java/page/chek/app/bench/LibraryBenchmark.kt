package page.chek.app.bench

import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import page.chek.app.data.StoreFiles
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.Locator
import page.chek.app.data.api.PublicationKind
import page.chek.app.home.HomeServers
import page.chek.app.home.continueReading
import page.chek.app.library.Book
import page.chek.app.library.LibraryFilter
import page.chek.app.library.LibraryOptions
import page.chek.app.library.LibrarySort
import page.chek.app.library.StoredLibrary
import page.chek.app.library.arrange
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.SavedPosition
import page.chek.app.search.KindFilter
import page.chek.app.search.matching
import java.io.File
import java.nio.file.Files
import java.util.Random

/**
 * Times what the Library, Search and Home screens and the stores behind
 * them do when the library holds 10,000 books. Run it with
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*LibraryBenchmark*' -Pbench
 *
 * and read the `BENCH android` lines, or `app/build/bench/library.json`.
 * `-Pbench.items=50000` changes the size, and `-Pbench.seed` keeps the
 * library's two files in `app/build/bench/seed` to put on a phone.
 * Without `-Pbench` it's skipped, so the ordinary test run stays quick.
 *
 * It runs the app's own code on the computer's JVM, not on a phone, so
 * the numbers compare one commit with another; a phone is several times
 * slower. Drawing and scrolling need the app on a screen and aren't
 * measured here: `docs/big-libraries.md` lists what to check by hand.
 */
class LibraryBenchmark {
    private val count = System.getProperty("chek.bench.items")?.toIntOrNull() ?: 10_000
    private val results = linkedMapOf<String, Map<String, Double>>()

    @Test
    fun tenThousandBooks() {
        assumeTrue("Run with -Pbench", System.getProperty("chek.bench") == "true")
        val folder = Files.createTempDirectory("chek-bench").toFile()
        try {
            val books = books(count)
            val positions = positions(books)

            // Launch: both stores read and decode their whole file before the first screen draws.
            val libraryFile = File(folder, "library.json").apply { writeText(ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = books))) }
            val positionsFile = File(folder, "positions.json")
            ProgressStore(positionsFile).apply { saveAll(positions) }
            StoreFiles.flush()
            // Kept on request, to put the same library on a phone: see docs/big-libraries.md.
            System.getProperty("chek.bench.seed")?.let { seed ->
                File(seed).mkdirs()
                // Without covers, since no cover files go with them.
                File(seed, "library.json").writeText(ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = books.map { it.copy(hasCover = false) })))
                positionsFile.copyTo(File(seed, "positions.json"), overwrite = true)
            }
            record("files.library-json-mb", libraryFile.length() / 1_048_576.0)
            record("files.positions-json-mb", positionsFile.length() / 1_048_576.0)
            time("launch.read-library") { ChekJson.decodeFromString(StoredLibrary.serializer(), libraryFile.readText()).books.size }
            time("launch.read-positions") { ProgressStore(positionsFile).positions.value.size }

            // Library: every order, then every filter.
            for (sort in LibrarySort.entries) {
                time("library.arrange.${sort.name.lowercase()}") { arrange(books, positions, LibraryOptions(sort = sort)).size }
            }
            for (filter in listOf(LibraryFilter.Books, LibraryFilter.Comics, LibraryFilter.Finished)) {
                time("library.arrange.filter-${filter.name.lowercase()}") { arrange(books, positions, LibraryOptions(filter = filter)).size }
            }

            // Search runs on every keystroke.
            for ((name, text) in listOf("word" to "dragon", "two-words" to "silent dragon", "one-letter" to "a", "no-match" to "zzzqqq")) {
                time("search.$name") { matching(books, text, KindFilter.All).size }
            }

            // Home redoes this whenever a place is saved.
            time("home.continue-reading") { continueReading(books, positions, HomeServers(), emptySet()).size }
            time("home.recently-added") {
                books.filter { positions[it.ref.storageKey] == null }.sortedByDescending { it.addedAt }.take(20).size
            }

            // Adding one book turns the whole library into text and writes it again.
            time("library.write-after-one-import") {
                val text = ChekJson.encodeToString(StoredLibrary.serializer(), StoredLibrary(books = books))
                File(folder, "library.json.tmp").writeText(text)
                text.length
            }

            // A page turn saves one place.
            val turning = ProgressStore(positionsFile)
            val key = books.first().ref.storageKey
            var page = 0
            time("reader.page-turn-save", runs = 200) {
                page++
                turning.save(key, SavedPosition(Locator(href = "page-$page"), progression = page / 1000.0))
                StoreFiles.flush()
                1
            }

            // Select All, then Mark as Finished or Mark as Unread, in a library nobody has read yet.
            val marking = ProgressStore(File(folder, "marking.json"))
            val finished = books.associate { it.ref.storageKey to SavedPosition(Locator(href = ""), progression = 1.0, title = it.title) }
            once("library.mark-all-finished.main-thread", "library.mark-all-finished.until-saved") { marking.saveAll(finished) }
            once("library.mark-all-unread.main-thread", "library.mark-all-unread.until-saved") { marking.removeAll(finished.keys) }

            // What the library and every place cost to keep in memory.
            record("memory.books-and-positions-mb", heldMegabytes { books(count).let { it to positions(it) } })
        } finally {
            folder.deleteRecursively()
        }
        val out = File(System.getProperty("chek.bench.out") ?: "build/bench/library.json")
        out.parentFile.mkdirs()
        out.writeText(Json { prettyPrint = true }.encodeToString(results as Map<String, Map<String, Double>>))
    }

    // MARK: Timing

    /** Runs [body] cold once, then warm, and keeps the first run and the median of the rest. */
    private fun time(name: String, runs: Int = 15, body: () -> Int) {
        val times = DoubleArray(runs)
        var rows = 0
        for (i in 0 until runs) {
            val start = System.nanoTime()
            rows = body()
            times[i] = (System.nanoTime() - start) / 1e6
        }
        val median = times.drop(1).sorted().let { it[it.size / 2] }
        results[name] = mapOf("medianMs" to median, "firstMs" to times[0], "rows" to rows.toDouble())
        println("BENCH android %-40s median=%8.2f ms  first=%8.2f ms  rows=%d".format(name, median, times[0], rows))
    }

    /** One run of something too slow to repeat: how long the caller waits, and how long until it's on disk. */
    private fun once(callerName: String, savedName: String, body: () -> Unit) {
        val start = System.nanoTime()
        body()
        val caller = (System.nanoTime() - start) / 1e6
        StoreFiles.flush()
        val saved = (System.nanoTime() - start) / 1e6
        record(callerName, caller, "ms")
        record(savedName, saved, "ms")
    }

    private fun record(name: String, value: Double, unit: String = "") {
        results[name] = mapOf("value" to value)
        println("BENCH android %-40s %8.2f %s".format(name, value, unit))
    }

    private fun heldMegabytes(make: () -> Any): Double {
        fun used(): Long {
            repeat(3) { System.gc(); Thread.sleep(50) }
            return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        }
        val before = used()
        val held = make()
        val after = used()
        check(held.hashCode() != 1)
        return (after - before) / 1_048_576.0
    }

    // MARK: The library

    /** The same books every run: half comics in series, the rest books, added over three years. */
    private fun books(count: Int): List<Book> {
        val random = Random(0xC4EC)
        val now = 1_800_000_000_000L
        return List(count) { i ->
            val comic = i % 2 == 0
            val series = "${ADJECTIVES[i / 40 % ADJECTIVES.size]} ${NOUNS[i / 480 % NOUNS.size]} ${i / 5760 + 1}"
            Book(
                id = java.util.UUID(random.nextLong(), random.nextLong()).toString(),
                title = if (comic) "$series, Vol. ${i % 40 / 2 + 1}"
                else "The ${ADJECTIVES[random.nextInt(ADJECTIVES.size)]} ${NOUNS[random.nextInt(NOUNS.size)]} of ${SURNAMES[random.nextInt(SURNAMES.size)]} $i",
                authors = "${SURNAMES[i % SURNAMES.size]} ${SURNAMES[i / SURNAMES.size % SURNAMES.size]}",
                seriesTitle = if (comic) series else null,
                seriesPosition = if (comic) (i % 40 / 2 + 1).toDouble() else null,
                format = if (comic) "cbz" else "epub",
                kind = if (comic) PublicationKind.Comic else PublicationKind.Book,
                addedAt = now - (random.nextDouble() * 94_608_000_000).toLong(),
                fileName = if (comic) "book.cbz" else "book.epub",
                fileSize = 300_000L + random.nextInt(80_000_000),
                hasCover = true,
            )
        }
    }

    /** A third of the books started and a tenth finished, plus 2,000 places in shared libraries. */
    private fun positions(books: List<Book>): Map<String, SavedPosition> {
        val random = Random(0xBEEF)
        val positions = linkedMapOf<String, SavedPosition>()
        books.forEachIndexed { i, book ->
            if (i % 3 != 0) return@forEachIndexed
            positions[book.ref.storageKey] = SavedPosition(
                locator = Locator(href = "chapter-3.xhtml", type = "application/xhtml+xml", locations = Locator.Locations(progression = 0.4, totalProgression = 0.31)),
                progression = if (i % 10 == 0) 1.0 else 0.01 + random.nextDouble() * 0.94,
                updatedAt = book.addedAt + random.nextInt(86_400_000),
                title = book.title,
            )
        }
        repeat(2_000) { i ->
            positions["server/8a1c/$i"] = SavedPosition(Locator(href = "page-$i"), progression = random.nextDouble(), updatedAt = 1_790_000_000_000L + i, revision = i.toLong())
        }
        return positions
    }

    private companion object {
        val ADJECTIVES = listOf("Silent", "Crimson", "Last", "Hidden", "Iron", "Paper", "Midnight", "Golden", "Broken", "Distant", "Hollow", "Wandering")
        val NOUNS = listOf("Dragon", "Garden", "Empire", "Voyage", "Detective", "Kingdom", "Orchard", "Machine", "Witch", "Harbor", "Archive", "Comet")
        val SURNAMES = listOf("Tanaka", "Okafor", "Lindqvist", "Moreau", "Sato", "Haddad", "Novak", "Castillo", "Ito", "Brandt", "Mwangi", "Petrov")
    }
}
