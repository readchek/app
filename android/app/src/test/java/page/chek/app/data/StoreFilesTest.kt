package page.chek.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class StoreFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun writesOverTheOldFileAndLeavesNothingBeside() {
        val file = File(temp.root, "library.json")
        StoreFiles.write(file, "one")
        StoreFiles.write(file, "two")
        assertEquals("two", file.readText())
        assertEquals(listOf("library.json"), temp.root.list()!!.toList())
    }

    /** A write that can't land must say so, and what was there must stay. */
    @Test fun aWriteThatCanNotLandThrowsAndKeepsWhatWasThere() {
        // A folder with something in it can't be replaced by a file.
        val file = temp.newFolder("library.json")
        File(file, "kept").writeText("still here")
        assertThrows(IOException::class.java) { StoreFiles.write(file, "new") }
        assertTrue(file.isDirectory)
        assertEquals("still here", File(file, "kept").readText())
        assertFalse(File(temp.root, "library.json.tmp").exists())
    }

    @Test fun aWriteThatCanNotStartThrows() {
        // The folder the file belongs in is a file itself.
        val blocker = temp.newFile("not-a-folder")
        assertThrows(IOException::class.java) { StoreFiles.write(File(blocker, "library.json"), "new") }
    }

    /** A queued write that has read its value must not land over a newer one. */
    @Test fun aQueuedWriteNeverLandsOverANewerOne() {
        val file = File(temp.root, "library.json")
        var value = "old"
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        StoreFiles.writeLater(file) { value.also { reading.countDown(); resume.await() } }
        reading.await()
        value = "new"
        val direct = thread { StoreFiles.write(file) { value } }
        // Long enough for the direct write to go ahead, if nothing held it.
        direct.join(200)
        resume.countDown()
        direct.join()
        StoreFiles.flush()
        assertEquals("new", file.readText())
    }
}
