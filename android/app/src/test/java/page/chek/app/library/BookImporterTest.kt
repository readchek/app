package page.chek.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import page.chek.app.data.api.PublicationKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What the importer does around a file, with no device: the copy, the
 * check that it's a book, and what's left when it isn't. Covers aren't
 * drawn here, since that needs Android's image decoder.
 */
class BookImporterTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var root: File
    private lateinit var staging: File
    private val books = mutableListOf<Book>()

    @Before fun folders() {
        root = temp.newFolder("books")
        staging = temp.newFolder("importing")
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun comic(pages: Int = 2, seed: Int = 0) =
        zip(*(1..pages).map { "page$it.jpg" to ByteArray(64) { b -> (b + it + seed).toByte() } }.toTypedArray())

    /** A tar of one file, as `tar` writes it. */
    private fun tar(name: String, content: ByteArray): ByteArray {
        val header = ByteArray(512)
        name.toByteArray().copyInto(header)
        "0000644\u0000".toByteArray().copyInto(header, 100)
        String.format("%011o\u0000", content.size).toByteArray().copyInto(header, 124)
        header[156] = '0'.code.toByte()
        "ustar\u000000".toByteArray().copyInto(header, 257)
        val padded = content.copyOf((content.size + 511) / 512 * 512)
        return header + padded + ByteArray(1024)
    }

    /** Imports as the store does: each file sees the books added before it. */
    private fun add(name: String, bytes: ByteArray): ImportOutcome =
        BookImporter.importFile(name, { bytes.inputStream() }, root, staging, books).also {
            if (it is ImportOutcome.Added) books += it.book
        }

    private fun problem(name: String, bytes: ByteArray): ImportProblem = problem(name) { bytes.inputStream() }

    private fun problem(name: String, open: () -> InputStream?): ImportProblem =
        try {
            BookImporter.importFile(name, open, root, staging, books)
            fail("$name should not have been added")
            throw AssertionError()
        } catch (e: ImportException) {
            e.problem
        }

    private fun assertNothingLeft(bookFolders: Int = books.size) {
        assertEquals("staging", emptyList<String>(), staging.list()!!.toList())
        assertEquals("book folders", bookFolders, root.list()!!.size)
    }

    @Test fun addsAComicIntoAFolderOfItsOwn() {
        val bytes = comic()
        val added = add("Saga 001.cbz", bytes) as ImportOutcome.Added
        assertEquals("Saga 001", added.book.title)
        assertEquals("cbz", added.book.format)
        assertEquals(PublicationKind.Comic, added.book.kind)
        assertEquals(bytes.size.toLong(), added.book.fileSize)
        assertTrue(added.book.file(root).readBytes().contentEquals(bytes))
        assertNothingLeft()
    }

    @Test fun theSameFileTwiceIsOneBook() {
        val bytes = comic()
        val first = add("Saga 001.cbz", bytes) as ImportOutcome.Added
        // Whatever it's called the second time.
        val second = add("Saga 001 (1).cbz", bytes) as ImportOutcome.AlreadyHere
        assertEquals(first.book, second.book)
        assertTrue(first.book.file(root).readBytes().contentEquals(bytes))
        assertNothingLeft(bookFolders = 1)
    }

    @Test fun theSameNameWithOtherPagesIsAnotherBook() {
        val first = add("Saga.cbz", comic(seed = 1)) as ImportOutcome.Added
        val second = add("Saga.cbz", comic(seed = 2)) as ImportOutcome.Added
        assertNotEquals(first.book.id, second.book.id)
        assertNothingLeft(bookFolders = 2)
    }

    @Test fun anEmptyFileSaysSo() {
        assertEquals(ImportProblem.Empty, problem("empty.epub", ByteArray(0)))
        assertNothingLeft()
    }

    @Test fun aFileThatIsNoBookSaysSo() {
        assertEquals(ImportProblem.Unsupported, problem("holiday.jpg", ByteArray(2000) { 7 }))
        assertEquals(ImportProblem.Unsupported, problem("notes.cbz", "just some words".toByteArray()))
        assertEquals(ImportProblem.Unsupported, problem("no extension", "just some words".toByteArray()))
        assertNothingLeft()
    }

    @Test fun aComicCutShortSaysItIsDamaged() {
        val bytes = comic(pages = 6)
        assertEquals(ImportProblem.DamagedComic, problem("cut.cbz", bytes.copyOf(bytes.size / 2)))
        assertNothingLeft()
    }

    @Test fun anArchiveWithNoImagesHasNoPages() {
        assertEquals(ImportProblem.NoPages, problem("papers.zip", zip("readme.txt" to "hello".toByteArray())))
        assertNothingLeft()
    }

    @Test fun anEpubCutShortSaysItIsDamaged() {
        val bytes = zip("mimetype" to "application/epub+zip".toByteArray(), "META-INF/container.xml" to ByteArray(4000) { 60 })
        assertEquals(ImportProblem.DamagedBook, problem("cut.epub", bytes.copyOf(bytes.size - 40)))
        assertNothingLeft()
    }

    @Test fun aFileThatCanNotBeOpenedSaysSo() {
        assertEquals(ImportProblem.CantOpen, problem("gone.epub") { null })
        assertEquals(ImportProblem.CantOpen, problem("gone.epub") { throw java.io.FileNotFoundException("gone") })
        assertEquals(ImportProblem.CantOpen, problem("locked.epub") { throw SecurityException("no leave") })
        assertNothingLeft()
    }

    /** Gives `good` bytes, then fails as a copy does when the other app goes away or the disk fills. */
    private fun failingAfter(good: Int, error: IOException) = object : InputStream() {
        private var given = 0
        override fun read(): Int = if (given++ < good) 'P'.code else throw error
    }

    @Test fun aCopyThatStopsHalfwayLeavesNoBook() {
        assertEquals(ImportProblem.Other, problem("half.cbz") { failingAfter(5000, IOException("read failed: EIO (I/O error)")) })
        assertEquals(ImportProblem.NoSpace, problem("big.cbz") { failingAfter(5000, IOException("write failed: ENOSPC (No space left on device)")) })
        assertNothingLeft()
        // And the same file can simply be added again.
        assertTrue(add("half.cbz", comic()) is ImportOutcome.Added)
        assertNothingLeft()
    }

    @Test fun aBadFileDoesNotStopTheOnesAfterIt() {
        val results = listOf(
            "one.cbz" to comic(seed = 1),
            "broken.cbz" to comic(seed = 2).copyOf(30),
            "empty.pdf" to ByteArray(0),
            "one again.cbz" to comic(seed = 1),
            "notes.txt" to "words".toByteArray(),
        ).map { (name, bytes) ->
            try {
                add(name, bytes)::class.simpleName
            } catch (e: ImportException) {
                e.problem.name
            }
        }
        assertEquals(listOf("Added", "DamagedComic", "Empty", "AlreadyHere", "Added"), results)
        assertNothingLeft(bookFolders = 2)
    }

    @Test fun goesByWhatTheFileIsNotWhatItIsCalled() {
        assertEquals("pdf", (add("wrongly named.epub", "%PDF-1.7\n1 0 obj".toByteArray()) as ImportOutcome.Added).book.format)
        assertEquals("cbz", (add("download", comic()) as ImportOutcome.Added).book.format)
        assertEquals("cbt", (add("pages.bin", tar("001.png", ByteArray(700) { 3 })) as ImportOutcome.Added).book.format)
        assertNothingLeft()
    }

    @Test fun aComicInATarIsAdded() {
        val added = add("Strip.cbt", tar("001.png", ByteArray(700) { 3 })) as ImportOutcome.Added
        assertEquals(PublicationKind.Comic, added.book.kind)
        assertEquals(ImportProblem.NoPages, problem("letters.cbt", tar("letter.txt", "hello".toByteArray())))
        assertEquals(ImportProblem.DamagedComic, problem("not a tar.cbt", ByteArray(3000) { 'x'.code.toByte() }))
        assertNothingLeft()
    }

    @Test fun oddNamesStayInsideTheLibrary() {
        val names = listOf(
            "../../../escape.txt", "/etc/passwd.txt", "a/b:c.txt", ".txt", "..txt", "📚 книга 本.txt",
            "x".repeat(4000) + ".txt", "tab\tand\nnewline.txt", "nul\u0000byte.txt", "CON.txt", " .txt",
        )
        for ((index, name) in names.withIndex()) {
            val added = add(name, "words $index".toByteArray()) as ImportOutcome.Added
            assertEquals("book.txt", added.book.fileName)
            assertEquals(root.canonicalFile, added.book.file(root).canonicalFile.parentFile!!.parentFile)
            assertFalse(added.book.title.isBlank())
        }
        assertEquals("Untitled", books[3].title)
        assertEquals("📚 книга 本", books[5].title)
        assertNothingLeft(bookFolders = names.size)
        // Nothing was written beside the two folders.
        assertEquals(setOf("books", "importing"), temp.root.list()!!.toSet())
    }

    /**
     * Thousands of damaged files: real ones cut short, with bytes flipped,
     * or just noise, under every extension. Each either becomes a book or
     * is refused with a reason; none throws anything else or leaves a
     * half-made book.
     */
    @Test fun damagedFilesAreAddedOrRefusedAndNeverAnythingElse() {
        val random = Random(20261231)
        val seeds = listOf(
            comic(pages = 3),
            zip("mimetype" to "application/epub+zip".toByteArray(), "META-INF/container.xml" to "<container/>".toByteArray()),
            tar("001.png", ByteArray(900) { 5 }),
            "%PDF-1.7\n%âãÏÓ\n1 0 obj\n<<>>\nendobj\ntrailer\n%%EOF".toByteArray(Charsets.ISO_8859_1),
            "Plain words.\n".repeat(20).toByteArray(),
        )
        val extensions = listOf("epub", "cbz", "zip", "cbt", "tar", "pdf", "txt", "md", "", "EPUB", "jpg")
        var added = 0
        var refused = 0
        repeat(3000) { round ->
            val seed = seeds[random.nextInt(seeds.size)]
            val bytes = when (random.nextInt(4)) {
                0 -> seed.copyOf(random.nextInt(seed.size + 1))
                1 -> seed.copyOf().also { copy -> repeat(1 + random.nextInt(8)) { copy[random.nextInt(copy.size)] = random.nextInt(256).toByte() } }
                2 -> ByteArray(random.nextInt(2048)).also(random::nextBytes)
                else -> seed.copyOf(random.nextInt(seed.size + 1)) + ByteArray(random.nextInt(600)).also(random::nextBytes)
            }
            val name = "file$round." + extensions[random.nextInt(extensions.size)]
            try {
                // Against an empty library, so a repeat isn't taken for a duplicate.
                when (BookImporter.importFile(name, { bytes.inputStream() }, root, staging, emptyList())) {
                    is ImportOutcome.Added -> added++
                    is ImportOutcome.AlreadyHere -> fail("nothing to be a duplicate of")
                }
            } catch (e: ImportException) {
                refused++
            }
            assertEquals("staging after $name", 0, staging.list()!!.size)
            assertEquals("book folders after $name", added, root.list()!!.size)
        }
        assertEquals(3000, added + refused)
        assertTrue("some were added ($added)", added > 100)
        assertTrue("some were refused ($refused)", refused > 100)
    }

    @Test fun aFileStalledWhereItComesFromHoldsBackNoOther() {
        // The first file's copy never ends while the others are fetched and added.
        val release = java.util.concurrent.CountDownLatch(1)
        val stalledBytes = comic(seed = 9)
        val stalled = java.util.concurrent.Executors.newSingleThreadExecutor().submit<StagedFile> {
            BookImporter.stage("Stalled.cbz", { release.await(); stalledBytes.inputStream() }, staging)
        }
        assertTrue(add("one.cbz", comic(seed = 1)) is ImportOutcome.Added)
        assertTrue(add("two.cbz", comic(seed = 2)) is ImportOutcome.Added)
        assertFalse(stalled.isDone)
        assertEquals(2, root.list()!!.size)

        release.countDown()
        val staged = stalled.get(10, java.util.concurrent.TimeUnit.SECONDS)
        val outcome = BookImporter.finish(staged, root, books)
        assertTrue(outcome is ImportOutcome.Added)
        assertNothingLeft(bookFolders = 3)
    }

    @Test fun twoCopiesFetchedAtOnceStillMakeOneBook() {
        val bytes = comic(seed = 4)
        // Both are fetched before either becomes a book, as when picked together.
        val first = BookImporter.stage("Saga.cbz", { bytes.inputStream() }, staging)
        val second = BookImporter.stage("Saga copy.cbz", { bytes.inputStream() }, staging)
        val added = BookImporter.finish(first, root, books) as ImportOutcome.Added
        books += added.book
        val again = BookImporter.finish(second, root, books) as ImportOutcome.AlreadyHere
        assertEquals(added.book, again.book)
        assertNothingLeft(bookFolders = 1)
    }
}
