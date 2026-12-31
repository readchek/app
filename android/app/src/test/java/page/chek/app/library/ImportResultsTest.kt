package page.chek.app.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/** When the result of an import is said, and that each file is said once. */
class ImportResultsTest {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private var inFlight = 0
    private val results = ImportResults(scope, patienceMs = PATIENCE) { inFlight > 0 }

    @After fun stop() {
        scope.cancel()
        thread.close()
    }

    /** Runs [block] where the store would, one step at a time. */
    private fun <T> onStore(block: () -> T): T = runBlocking { withContext(thread) { block() } }

    private fun start(files: Int) = onStore { inFlight += files }

    private fun finish(change: (ImportReport) -> ImportReport) = onStore {
        results.record(change)
        inFlight--
        results.fileFinished()
    }

    private fun fail(name: String) = finish { it.copy(failures = it.failures + ImportFailure(name, "It can't be opened", null)) }
    private fun add() = finish { it.copy(added = it.added + 1) }

    private fun shownNames(): List<String>? = onStore {
        if (results.shown.value && results.report.value.needsShowing) results.report.value.failures.map { it.fileName } else null
    }

    private fun settle() = Thread.sleep(PATIENCE * 3)

    @Test fun booksThatAreSimplyAddedSayNothingAndAreNotCountedLater() {
        start(2)
        add()
        add()
        settle()
        assertEquals(null, shownNames())
        assertEquals(ImportReport(), results.report.value)
    }

    @Test fun theLastFileShowsTheResultAtOnce() {
        start(2)
        add()
        fail("bad.cbz")
        // No waiting: nothing else is on its way.
        Thread.sleep(PATIENCE / 4)
        assertEquals(listOf("bad.cbz"), shownNames())
        assertEquals(1, results.report.value.added)
    }

    @Test fun aStalledFileHoldsTheResultBackOnlyForAWhile() {
        start(2)
        fail("bad.cbz")
        assertEquals(null, shownNames())
        settle()
        assertEquals(listOf("bad.cbz"), shownNames())
    }

    @Test fun aFileThatFailsWhileTheResultIsUpJoinsIt() {
        start(2)
        fail("first.cbz")
        settle()
        fail("late.cbz")
        settle()
        assertEquals(listOf("first.cbz", "late.cbz"), shownNames())
    }

    @Test fun aFileThatFailsAfterTheResultWasDismissedIsSaidOnce() {
        start(2)
        fail("first.cbz")
        settle()
        onStore { results.dismiss() }
        settle()
        assertEquals(null, shownNames())

        fail("late.cbz")
        settle()
        assertEquals(listOf("late.cbz"), shownNames())
        onStore { results.dismiss() }
        settle()
        assertEquals(null, shownNames())
        assertEquals(ImportReport(), results.report.value)
    }

    /**
     * A book added while the result is up puts it on its way up again. If
     * it's dismissed just then, it must not come back with nothing to say,
     * or open early for the next file.
     */
    @Test fun dismissingAResultOnItsWayUpStopsIt() {
        start(4)
        fail("first.cbz")
        settle()
        add()
        onStore { results.dismiss() }
        settle()
        assertFalse(results.shown.value)

        // The next failure waits its while again, since a file is still on its way.
        fail("late.cbz")
        assertEquals(null, shownNames())
        settle()
        assertEquals(listOf("late.cbz"), shownNames())
        assertTrue(results.shown.value)
    }

    private companion object {
        const val PATIENCE = 200L
    }
}
