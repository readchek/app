package page.chek.app.reader

import kotlinx.coroutines.CancellationException
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.Locator
import page.chek.app.data.api.ProgressUpdate
import page.chek.app.data.api.saveProgress
import kotlin.math.abs

/** What to do about a save the server refused because its place had moved on. */
sealed interface ConflictAnswer {
    /** Another device is somewhere else; the reader chooses. */
    data class Ask(val other: OtherDevicePosition) : ConflictAnswer

    /** Both are at about the same place, as when an earlier save arrived but its answer didn't. */
    data object CatchUp : ConflictAnswer

    /** The server has no place at all, or only this device's own earlier one, so this one goes again. */
    data object SendAgain : ConflictAnswer
}

/**
 * [unanswered] is the place this device last sent without hearing back.
 * When the server holds exactly that, the save in the way was this
 * device's own, and the newer place goes over it.
 */
fun conflictAnswer(current: ChekApi.Progress, sent: Locator, unanswered: Locator? = null): ConflictAnswer {
    val theirs = current.locator ?: return ConflictAnswer.SendAgain
    if (theirs.isNear(sent)) return ConflictAnswer.CatchUp
    if (unanswered != null && theirs == unanswered) return ConflictAnswer.SendAgain
    return ConflictAnswer.Ask(OtherDevicePosition(theirs, current.device, current.updatedAt, current.revision))
}

/** Whether two places are on about the same page, so moving between them isn't worth asking about. */
fun Locator.isNear(other: Locator): Boolean {
    val mine = locations.totalProgression
    val theirs = other.locations.totalProgression
    if (mine != null && theirs != null) return abs(mine - theirs) < 0.002
    return href == other.href && abs((locations.progression ?: 0.0) - (other.locations.progression ?: 0.0)) < 0.01
}

/** Whether a failed save is worth sending again soon: the server wasn't reached, or was failing. */
fun Throwable.isWorthSendingAgain(): Boolean = when (this) {
    is ChekError.Offline -> true
    is ChekError.Server -> status >= 500 || status == 429
    is ChekError -> false
    else -> true
}

/**
 * Sends one place that was read on top of [expected]. Gives the revision
 * the server now holds that place at, or null when another device is
 * somewhere else and the reader has to choose, which the reader asks about
 * when the book next opens. Fails as [send] does when the server can't be
 * reached.
 */
suspend fun sendPlace(locator: Locator, expected: Long, send: suspend (ProgressUpdate) -> ChekApi.Progress): Long? {
    var revision = expected
    // Twice at most: once more when the server turned out to have no place.
    repeat(2) {
        try {
            return send(ProgressUpdate(revision, locator)).revision
        } catch (e: ChekError.ProgressConflict) {
            when (conflictAnswer(e.current, locator)) {
                ConflictAnswer.CatchUp -> return e.current.revision
                ConflictAnswer.SendAgain -> revision = e.current.revision
                is ConflictAnswer.Ask -> return null
            }
        }
    }
    return null
}

/**
 * Sends every place read while its server couldn't be reached, so a book
 * read offline shows up on other devices without being opened here again.
 * Runs when the app opens and when a reader closes.
 */
suspend fun AppContainer.sendUnsentPlaces() {
    val waiting = progress.positions.value.filter { it.value.unsent }.keys
    for (key in waiting) {
        val ref = PublicationRef.Server.fromStorageKey(key) ?: continue
        val client = servers.client(ref.serverId) ?: continue
        // As it is now: an open reader may have sent it, or moved on, since the list was made.
        val position = progress.position(key)?.takeIf { it.unsent } ?: continue
        try {
            val revision = sendPlace(position.locator, position.revision ?: 0) { client.saveProgress(ref.publicationId, it) } ?: continue
            progress.noteSent(key, position.locator, revision)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Still unreachable, or signed out: it waits for next time. One
            // the server will never take, such as for a book that's gone
            // from the library, has nowhere to be sent.
            val refused = e is ChekError.NotFound || (e is ChekError.Server && e.status in 400..499 && e.status != 408 && e.status != 429)
            if (refused) progress.noteSent(key, position.locator, position.revision ?: 0)
        }
    }
}

/** A page of a book as its reader reports it: the part of the book, and the page of how many in it. */
data class ShownPage(val resource: Int, val page: Int, val pageCount: Int)

/**
 * Whether a book's reader turned to the page it reports, rather than the
 * page being laid out again under it. Opening a book, turning the phone
 * and a new text size all report the page that holds the place, which
 * starts before the place itself.
 */
fun turned(from: ShownPage?, to: ShownPage): Boolean {
    if (from == null) return false
    if (from.resource != to.resource) return true
    return from.pageCount == to.pageCount && from.page != to.page
}

/**
 * Tells the places a reader turned to from the pages that only hold the
 * place it already had. Keeping one of those would move the place, back
 * to the top of a book's page or on to the end of a comic's spread,
 * for every device and without a page being read.
 *
 * [start] is the place the publication opens at, when it opens at one.
 */
class NewPlaces(private val start: Locator?) {
    private var previous: ReaderLocation? = null
    /** For a comic or PDF, the page the kept place is on, from 1. */
    private var keptPosition: Int? = null
    private var finished = (start?.locations?.totalProgression ?: 0.0) >= 1.0
    private val startsOver = finished
    private var opened = false
    private var arrivingAt: Locator? = null

    /** The reader is being taken to a place that's already kept, such as another device's. */
    fun arriveAt(locator: Locator) {
        arrivingAt = locator
        finished = (locator.locations.totalProgression ?: 0.0) >= 1.0
    }

    /** Whether [place], as the reader just reported it, is a new place to keep. */
    fun isNew(place: ReaderLocation): Boolean {
        val before = previous
        previous = place
        val destination = arrivingAt
        val shown = place.shown
        if (shown == null) {
            // Comics and PDFs: the kept page is a page, wherever it's drawn.
            if (!opened) keptPosition = ReaderSession.pageIndex(start, place.count)?.plus(1)
            if (destination != null) keptPosition = ReaderSession.pageIndex(destination, place.count)?.plus(1)
            opened = true
            arrivingAt = null
            val kept = keptPosition
            val ends = place.atEnd && !finished
            if (!ends && kept != null && kept in place.firstPosition..place.position) return false
            keptPosition = place.position
            finished = place.atEnd
            return true
        }
        opened = true
        if (destination != null) {
            // The page it lands on. A page reported before the view took
            // the jump is in another part of the book, and isn't it.
            if (before != null || place.locator.href == destination.href) arrivingAt = null
            return false
        }
        // A finished book starts over, so its first page is a new place, as an unread book's is.
        val moved = if (before?.shown == null) start == null || startsOver else turned(before.shown, shown)
        if (!moved && !(place.atEnd && !finished)) return false
        finished = place.atEnd
        return true
    }
}
