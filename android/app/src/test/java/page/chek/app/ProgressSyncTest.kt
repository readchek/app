package page.chek.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.Locator
import page.chek.app.data.api.ProgressUpdate
import page.chek.app.reader.ConflictAnswer
import page.chek.app.reader.NewPlaces
import page.chek.app.reader.ReaderLocation
import page.chek.app.reader.OtherDevicePosition
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReaderSession
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.conflictAnswer
import page.chek.app.reader.isWorthSendingAgain
import page.chek.app.reader.sendPlace
import page.chek.app.reader.sent
import page.chek.app.reader.wasMarkedUnread
import java.io.IOException

/** Keeping a place in step with the server: what a refused save means, and what's sent later. */
class ProgressSyncTest {
    private fun page(number: Int) = ReaderSession.comicLocator(number - 1, 200)

    /** A server keeping one place, checking the revision as Chek's does. */
    private class Server(var current: ChekApi.Progress) {
        val sent = mutableListOf<ProgressUpdate>()
        var down = false

        fun save(update: ProgressUpdate): ChekApi.Progress {
            sent += update
            if (down) throw ChekError.Offline(IOException("unreachable"))
            if (update.expectedRevision != current.revision) throw ChekError.ProgressConflict(current)
            current = ChekApi.Progress(current.revision + 1, update.locator, "Pixel")
            return current
        }
    }

    @Test fun aConflictWithAnotherDeviceAsks() {
        val answer = conflictAnswer(ChekApi.Progress(4, page(90), "iPad"), page(12))
        assertEquals(ConflictAnswer.Ask(OtherDevicePosition(page(90), "iPad", null, 4)), answer)
    }

    @Test fun aConflictWithTheSamePlaceOnlyCatchesUp() {
        assertEquals(ConflictAnswer.CatchUp, conflictAnswer(ChekApi.Progress(4, page(12), "Pixel"), page(12)))
    }

    @Test fun aConflictWithNoPlaceSendsAgain() {
        assertEquals(ConflictAnswer.SendAgain, conflictAnswer(ChekApi.Progress(0), page(12)))
    }

    @Test fun aBookMarkedUnreadElsewhereLosesItsPlaceHere() {
        val here = SavedPosition(page(12), 0.06, revision = 3)
        assertTrue(wasMarkedUnread(ChekApi.Progress(4), here))
        // Lost by the server, as after a restore from a backup: this place goes again.
        assertFalse(wasMarkedUnread(ChekApi.Progress(0), here))
        assertFalse(wasMarkedUnread(ChekApi.Progress(3), here))
        // Read here since, offline, or never sent.
        assertFalse(wasMarkedUnread(ChekApi.Progress(4), here.copy(unsent = true)))
        assertFalse(wasMarkedUnread(ChekApi.Progress(4), here.copy(revision = null)))
        assertFalse(wasMarkedUnread(ChekApi.Progress(4, page(90)), here))
        assertFalse(wasMarkedUnread(ChekApi.Progress(4), null))
    }

    @Test fun aConflictWithThisDevicesOwnUnansweredSaveSendsAgain() {
        // Page 12 arrived but its answer was lost; the reader went on to page 30.
        assertEquals(ConflictAnswer.SendAgain, conflictAnswer(ChekApi.Progress(4, page(12), "Pixel"), page(30), unanswered = page(12)))
        // Another device saved since, so the place in the way is theirs.
        assertTrue(conflictAnswer(ChekApi.Progress(5, page(90), "iPad"), page(30), unanswered = page(12)) is ConflictAnswer.Ask)
    }

    @Test fun aPlaceReadOfflineIsSentOnTheRevisionItWasReadOn() = runBlocking {
        val server = Server(ChekApi.Progress(3, page(1), "Pixel"))
        assertEquals(4L, sendPlace(page(12), 3) { server.save(it) })
        assertEquals(page(12), server.current.locator)
    }

    @Test fun aSaveWhoseAnswerWasLostIsNotAConflict() = runBlocking {
        // The first try arrived; this device never heard, and sends it again.
        val server = Server(ChekApi.Progress(4, page(12), "Pixel"))
        assertEquals(4L, sendPlace(page(12), 3) { server.save(it) })
        assertEquals(1, server.sent.size)
    }

    @Test fun aPlaceAnotherDeviceReadPastWaitsForTheReader() = runBlocking {
        val server = Server(ChekApi.Progress(5, page(90), "iPad"))
        assertNull(sendPlace(page(12), 3) { server.save(it) })
        // Nothing was replaced.
        assertEquals(page(90), server.current.locator)
    }

    @Test fun aServerThatLostItsCopyTakesThePlaceAgain() = runBlocking {
        val server = Server(ChekApi.Progress(0))
        assertEquals(1L, sendPlace(page(12), 7) { server.save(it) })
        assertEquals(listOf(7L, 0L), server.sent.map { it.expectedRevision })
        assertEquals(page(12), server.current.locator)
    }

    @Test fun anUnreachableServerLeavesThePlaceWaiting() {
        val server = Server(ChekApi.Progress(3, page(1))).apply { down = true }
        assertThrows(ChekError.Offline::class.java) { runBlocking { sendPlace(page(12), 3) { server.save(it) } } }
        assertEquals(page(1), server.current.locator)
    }

    @Test fun onlyFailuresThatCanPassAreSentAgainSoon() {
        assertTrue(ChekError.Offline(IOException()).isWorthSendingAgain())
        assertTrue(ChekError.Server(503, null).isWorthSendingAgain())
        assertTrue(IOException().isWorthSendingAgain())
        assertFalse(ChekError.Unauthorized.isWorthSendingAgain())
        assertFalse(ChekError.NotFound.isWorthSendingAgain())
        assertFalse(ChekError.Server(400, null).isWorthSendingAgain())
    }

    @Test fun aSentPlaceStopsWaitingUnlessTheReaderMovedOn() {
        val waiting = SavedPosition(page(12), 0.055, revision = 3, unsent = true)
        assertEquals(waiting.copy(revision = 4, unsent = false), waiting.sent(page(12), 4))
        // A page turned during the save: still waiting, but on top of that save.
        val movedOn = waiting.copy(locator = page(13))
        assertEquals(movedOn.copy(revision = 4), movedOn.sent(page(12), 4))
        // An answer that arrives late never takes the revision back.
        assertEquals(5L, waiting.copy(revision = 5).sent(page(12), 4).revision)
    }

    @Test fun onlyServerPublicationsAreSent() {
        assertEquals(PublicationRef.Server("abc", 12), PublicationRef.Server.fromStorageKey("server/abc/12"))
        assertEquals("server/abc/12", PublicationRef.Server("abc", 12).storageKey)
        assertNull(PublicationRef.Server.fromStorageKey("local/abc"))
        assertNull(PublicationRef.Server.fromStorageKey("source/abc/site/12"))
        assertNull(PublicationRef.Server.fromStorageKey("server/abc/not-a-number"))
    }

    private fun bookPage(resource: Int, page: Int, pageCount: Int, turned: Boolean = false, atEnd: Boolean = false) = ReaderLocation(
        locator = Locator(href = "chapter-$resource.xhtml", type = "application/xhtml+xml", locations = Locator.Locations(progression = page.toDouble() / pageCount)),
        progression = 0.5,
        position = 1,
        count = 100,
        atEnd = atEnd,
        turned = turned,
    )

    private fun comicPages(first: Int, last: Int = first, count: Int = 200) = ReaderLocation(
        locator = ReaderSession.comicLocator(last - 1, count),
        progression = last.toDouble() / count,
        position = last,
        count = count,
        atEnd = last == count,
        firstPosition = first,
    )

    private val inChapterTwo = Locator(href = "chapter-2.xhtml", type = "application/xhtml+xml", locations = Locator.Locations(progression = 0.6, totalProgression = 0.3))
    private val finishedPlace = inChapterTwo.copy(locations = inChapterTwo.locations.copy(totalProgression = 1.0))

    @Test
    fun `the page a book opens on is not a new place`() {
        val places = NewPlaces(inChapterTwo)
        assertFalse(places.isNew(bookPage(2, 7, 12)))
        // Turning the phone and a larger text size lay the same place out again, some onto as many pages.
        assertFalse(places.isNew(bookPage(2, 3, 6)))
        assertFalse(places.isNew(bookPage(2, 2, 6)))
        assertTrue(places.isNew(bookPage(2, 3, 6, turned = true)))
        assertTrue(places.isNew(bookPage(3, 0, 9, turned = true)))
    }

    @Test
    fun `a page turned to while the phone turns is a new place`() {
        val places = NewPlaces(inChapterTwo)
        assertFalse(places.isNew(bookPage(2, 4, 18)))
        assertTrue(places.isNew(bookPage(2, 5, 14, turned = true)))
    }

    @Test
    fun `a book with no place, or a finished one, keeps its first page`() {
        val places = NewPlaces(null)
        assertTrue(places.isNew(bookPage(0, 0, 1)))
        assertFalse(places.isNew(bookPage(0, 0, 2)))
        assertTrue(NewPlaces(finishedPlace).isNew(bookPage(0, 0, 1)))
    }

    @Test
    fun `the last page finishes a book however it was reached`() {
        val places = NewPlaces(inChapterTwo)
        assertTrue(places.isNew(bookPage(2, 11, 12, atEnd = true)))
        assertFalse(places.isNew(bookPage(2, 5, 6, atEnd = true)))
    }

    @Test
    fun `going to another device's place keeps nothing until a page is turned`() {
        val places = NewPlaces(inChapterTwo)
        assertFalse(places.isNew(bookPage(2, 7, 12)))
        places.arriveAt(inChapterTwo.copy(href = "chapter-5.xhtml"))
        assertFalse(places.isNew(bookPage(5, 4, 12)))
        assertTrue(places.isNew(bookPage(5, 5, 12, turned = true)))
    }

    @Test
    fun `a place that arrives before the book opens keeps nothing until a page is turned`() {
        val places = NewPlaces(null)
        places.arriveAt(inChapterTwo)
        // The view had already opened at the start; the jump lands next.
        assertFalse(places.isNew(bookPage(2, 0, 12)))
        assertFalse(places.isNew(bookPage(2, 7, 12)))
        assertTrue(places.isNew(bookPage(2, 8, 12, turned = true)))
    }

    @Test
    fun `a book finished on another device starts over here`() {
        val places = NewPlaces(null)
        places.arriveAt(finishedPlace, opensThere = true)
        assertTrue(places.isNew(bookPage(0, 0, 14)))
        assertTrue(places.isNew(bookPage(0, 1, 14, turned = true)))
    }

    @Test
    fun `a finished place jumped to as the book opens stays finished`() {
        val places = NewPlaces(null)
        places.arriveAt(finishedPlace)
        assertFalse(places.isNew(bookPage(0, 0, 14)))
        assertFalse(places.isNew(bookPage(3, 6, 8, atEnd = true)))
    }

    @Test
    fun `a spread that holds the kept page is not a new place`() {
        val places = NewPlaces(page(18))
        assertFalse(places.isNew(comicPages(18, 19)))
        assertFalse(places.isNew(comicPages(18)))
        assertTrue(places.isNew(comicPages(20, 21)))
        assertFalse(places.isNew(comicPages(21)))
        assertTrue(places.isNew(comicPages(19)))
    }

    @Test
    fun `a comic with no place keeps its first page, and its last page finishes it`() {
        assertTrue(NewPlaces(null).isNew(comicPages(1)))
        val places = NewPlaces(page(199))
        assertTrue(places.isNew(comicPages(199, 200)))
        assertFalse(places.isNew(comicPages(200)))
    }

    @Test
    fun `going to another device's page keeps nothing until a page is turned`() {
        val places = NewPlaces(page(5))
        assertFalse(places.isNew(comicPages(5)))
        places.arriveAt(page(40))
        assertFalse(places.isNew(comicPages(40, 41)))
        assertTrue(places.isNew(comicPages(42, 43)))
    }
}
