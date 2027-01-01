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

/**
 * Whether the publication was marked as unread elsewhere since this device
 * last saved [here]. The server then has no place, but has counted past the
 * revision known here. One that lost its places, as after a restore from a
 * backup, hasn't. A place still waiting to be sent was read here, so it stays.
 */
fun wasMarkedUnread(remote: ChekApi.Progress, here: SavedPosition?): Boolean {
    val known = here?.revision ?: 0
    return here != null && !here.unsent && remote.locator == null && known > 0 && remote.revision > known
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

/**
 * Tells the places a reader turned to from the pages that only hold the
 * place it already had. Keeping one of those would move the place, back
 * to the top of a book's page or on to the end of a comic's spread,
 * for every device and without a page being read.
 *
 * [start] is the place the publication opens at, when it opens at one.
 */
class NewPlaces(private val start: Locator?) {
    /** For a comic or PDF, the page the kept place is on, from 1. */
    private var keptPosition: Int? = null
    private var finished = isFinished(start)
    /** Whether the page the publication opens on is itself a new place, as with no place yet or a finished one, which starts over. */
    private var keepsFirstPage = start == null || finished
    private var opened = false
    private var arrivingAt: Locator? = null

    private fun isFinished(locator: Locator?) = (locator?.locations?.totalProgression ?: 0.0) >= 1.0

    /**
     * The reader is being taken to a place that's already kept, such as
     * another device's. [opensThere] says it's where the publication will
     * open, rather than a jump in a view that's already there.
     */
    fun arriveAt(locator: Locator, opensThere: Boolean = false) {
        arrivingAt = locator
        finished = isFinished(locator)
        // A finished one starts over when it's opened at, but not when it's jumped to.
        keepsFirstPage = finished && opensThere
    }

    /** Whether [place], as the reader just reported it, is a new place to keep. */
    fun isNew(place: ReaderLocation): Boolean {
        val isFirst = !opened
        opened = true
        val turned = place.turned
        if (turned == null) {
            // Comics and PDFs: the kept page is a page, wherever it's drawn.
            if (isFirst) keptPosition = ReaderSession.pageIndex(start, place.count)?.plus(1)
            arrivingAt?.let { keptPosition = ReaderSession.pageIndex(it, place.count)?.plus(1) }
            arrivingAt = null
            val kept = keptPosition
            val ends = place.atEnd && !finished
            if (!ends && kept != null && kept in place.firstPosition..place.position) return false
            keptPosition = place.position
            finished = place.atEnd
            return true
        }
        // A book's reader says itself which pages were turned to.
        if (!turned && !(isFirst && keepsFirstPage) && !(place.atEnd && !finished)) return false
        finished = place.atEnd
        return true
    }
}
