package page.chek.app.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import page.chek.app.data.api.PublicationKind
import java.io.File
import java.io.IOException

class ImportFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(name: String, bytes: ByteArray): File = temp.newFile(name).apply { writeBytes(bytes) }

    private fun book(root: File, id: String, bytes: ByteArray): Book {
        File(root, id).mkdirs()
        File(root, "$id/book.txt").writeBytes(bytes)
        return Book(id = id, title = id, format = "txt", kind = PublicationKind.Text, fileName = "book.txt", fileSize = bytes.size.toLong())
    }

    @Test fun readsAnEntryUpToTheCapAndNothingPastIt() {
        val bytes = ByteArray(200_000) { it.toByte() }
        assertArrayEquals(bytes, ImportFiles.readCapped(bytes.inputStream(), 200_000))
        assertNull(ImportFiles.readCapped(bytes.inputStream(), 199_999))
        assertArrayEquals(ByteArray(0), ImportFiles.readCapped(ByteArray(0).inputStream(), 10))
    }

    @Test fun tellsSameBytesFromSameSize() {
        val big = ByteArray(300_000) { (it % 251).toByte() }
        val changed = big.copyOf().also { it[299_999] = 1 }
        assertTrue(ImportFiles.sameContent(file("a", big), file("b", big)))
        assertFalse(ImportFiles.sameContent(file("c", big), file("d", changed)))
        assertFalse(ImportFiles.sameContent(file("e", big), file("f", big.copyOf(10))))
        assertTrue(ImportFiles.sameContent(file("g", ByteArray(0)), file("h", ByteArray(0))))
    }

    @Test fun findsTheBookAFileAlreadyIs() {
        val root = temp.newFolder("books")
        val first = book(root, "one", "the same words".toByteArray())
        val second = book(root, "two", "not the same!!".toByteArray())
        assertEquals(first, ImportFiles.duplicateOf(file("again.txt", "the same words".toByteArray()), listOf(second, first), root))
        // Same size, other words: a different book.
        assertNull(ImportFiles.duplicateOf(file("other.txt", "other words 14".toByteArray()), listOf(first, second), root))
    }

    @Test fun aBookWhoseFileIsGoneIsNoDuplicate() {
        val root = temp.newFolder("books")
        val gone = Book(id = "gone", title = "Gone", format = "txt", kind = PublicationKind.Text, fileName = "book.txt", fileSize = 5)
        assertNull(ImportFiles.duplicateOf(file("new.txt", "hello".toByteArray()), listOf(gone), root))
    }

    @Test fun clearsWhatAnInterruptedImportLeft() {
        val staging = temp.newFolder("importing")
        val root = temp.newFolder("books")
        File(staging, "half/incoming").apply { parentFile!!.mkdirs(); writeText("half a book") }
        val kept = book(root, "kept", "a book".toByteArray())
        // An earlier version copied straight into the books folder.
        File(root, "leftover/incoming").apply { parentFile!!.mkdirs(); writeText("half") }

        ImportFiles.clearInterrupted(staging, root, setOf(kept.id))

        assertTrue(staging.exists())
        assertEquals(emptyList<String>(), staging.list()!!.toList())
        assertEquals(listOf("kept"), root.list()!!.toList())
        assertEquals("a book", kept.file(root).readText())
    }

    @Test fun keepsEveryFolderWhenTheListOfBooksCouldNotBeRead() {
        val staging = temp.newFolder("importing")
        val root = temp.newFolder("books")
        File(staging, "half").mkdirs()
        book(root, "one", "a".toByteArray())
        book(root, "two", "b".toByteArray())

        ImportFiles.clearInterrupted(staging, root, null)

        assertEquals(emptyList<String>(), staging.list()!!.toList())
        assertEquals(setOf("one", "two"), root.list()!!.toSet())
    }

    @Test fun clearingFoldersThatAreNotThereDoesNothing() {
        ImportFiles.clearInterrupted(File(temp.root, "none"), File(temp.root, "nothing"), emptySet())
    }

    @Test fun namesAFullDiskAndNothingElse() {
        assertEquals(ImportProblem.NoSpace, ImportFiles.problemOf(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(ImportProblem.NoSpace, ImportFiles.problemOf(RuntimeException("copy", IOException("No space left on device"))))
        assertEquals(ImportProblem.Other, ImportFiles.problemOf(IOException("read failed: EIO (I/O error)")))
        assertEquals(ImportProblem.Other, ImportFiles.problemOf(OutOfMemoryError()))
        assertEquals(ImportProblem.Empty, ImportFiles.problemOf(RuntimeException(ImportException(ImportProblem.Empty))))
    }

    @Test fun aCauseThatLoopsStillEnds() {
        val first = RuntimeException("a")
        val second = RuntimeException("b", first)
        first.initCause(second)
        assertEquals(ImportProblem.Other, ImportFiles.problemOf(first))
    }

    @Test fun onlyFilesThatWereNotSimplyAddedNeedSaying() {
        assertFalse(ImportReport().needsShowing)
        assertFalse(ImportReport(added = 4).needsShowing)
        assertTrue(ImportReport(added = 4, alreadyHere = listOf("a.epub")).needsShowing)
        assertTrue(ImportReport(failures = listOf(ImportFailure("b.cbz", "This Comic Can't Be Opened", null))).needsShowing)
    }

    @Test fun theResultListsEachKindOfEndingUnderItsReason() {
        val report = ImportReport(
            added = 2,
            alreadyHere = listOf("Emma (1).epub", "Emma.epub"),
            failures = listOf(
                ImportFailure("b.cbr", "Can't Read", "Reads EPUB."),
                ImportFailure("a.cbr", "Can't Read", "Reads EPUB."),
                ImportFailure("x.epub", "Damaged", null),
            ),
        )
        assertEquals(
            "2 books added.\n\nCan't Read\nReads EPUB.\n\na.cbr\nb.cbr\n\nx.epub\nDamaged\n\nAlready in your library.\n\nEmma (1).epub\nEmma.epub",
            reportSummary(report, added = "2 books added.", already = "Already in your library."),
        )
        assertEquals(
            "Emma.epub\nAlready in your library.",
            reportSummary(ImportReport(alreadyHere = listOf("Emma.epub")), added = "", already = "Already in your library."),
        )
    }
}
