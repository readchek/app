package page.chek.app.reader

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import page.chek.app.AppContainer
import page.chek.app.data.api.Comment
import page.chek.app.data.api.CommentOrder
import page.chek.app.data.api.CommentPage
import page.chek.app.data.api.commentOrders
import page.chek.app.data.api.commentReplies
import page.chek.app.data.api.commentSummary
import page.chek.app.data.api.comments
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.servers.withSession

/**
 * Readers' comments on a chapter read from a site, as its site shows them:
 * whether there are any, then a page at a time in the order chosen, with
 * each comment's replies loaded when asked for.
 *
 * Comments come only through extensions the server's admin trusts with
 * them, and only for reading. Nothing here posts or votes.
 */
@Stable
class ChapterComments(val chapter: SourceChapterRef, private val app: AppContainer) {
    sealed interface Availability {
        data object Looking : Availability
        /** The site gives none here, or the chapter has none. */
        data object None : Availability
        data class Available(val count: Int, val thread: String?) : Availability
    }

    /** One phase, so loading, failing and what's shown never disagree. */
    sealed interface Phase {
        data object Idle : Phase
        data object Loading : Phase
        data object Loaded : Phase
        data object LoadingMore : Phase
        data class Failed(val error: Throwable) : Phase
    }

    sealed interface Replies {
        data object Loading : Replies
        data class Loaded(val items: List<Comment>, val next: String?) : Replies
        data object Failed : Replies
    }

    var availability by mutableStateOf<Availability>(Availability.Looking)
        private set
    /** The site's name, as its extension is called. */
    var site by mutableStateOf("")
        private set
    /** The orders the site offers, its default first. */
    var orders by mutableStateOf<List<CommentOrder>>(emptyList())
        private set
    var order by mutableStateOf<CommentOrder?>(null)
        private set
    var phase by mutableStateOf<Phase>(Phase.Idle)
        private set
    var items by mutableStateOf<List<Comment>>(emptyList())
        private set
    private var next: String? = null
    var moreFailed by mutableStateOf(false)
        private set
    val replies = mutableStateMapOf<String, Replies>()

    /**
     * Whether the chapter's site shows comments at all. The reader keeps a
     * place for comments on every chapter of such a site, so the button
     * never comes and goes between chapters.
     */
    var isSupported by mutableStateOf(siteKey in supporting)
        private set

    private val siteKey: String get() = "${chapter.serverId}/${chapter.source}"

    /** Counts loads, so an answer for an order no longer chosen is dropped. */
    private var generation = 0

    val count: Int? get() = (availability as? Availability.Available)?.count
    val thread: String? get() = (availability as? Availability.Available)?.thread
    val hasMore: Boolean get() = next != null

    /** Finds out whether the chapter has comments. Any failure reads as none: comments never stand in the way of reading. */
    suspend fun look() {
        availability = Availability.Looking
        try {
            val installed = app.servers.withSession(chapter.serverId) { it.installedExtensions() }
            val source = installed.firstOrNull { it.id == chapter.source }
            val offered = source?.commentOrders
            if (source == null || offered == null) {
                availability = Availability.None
                isSupported = false
                supporting -= siteKey
                return
            }
            isSupported = true
            supporting += siteKey
            site = source.name
            orders = offered
            order = offered.firstOrNull()
            val summary = app.servers.withSession(chapter.serverId) { it.commentSummary(chapter.source, chapter.chapterId) }
            availability = if (summary == null || summary.count <= 0) Availability.None
            else Availability.Available(summary.count, summary.url?.let(::safeLink))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            availability = Availability.None
        }
    }

    suspend fun loadIfNeeded() {
        if (phase == Phase.Idle) load()
    }

    /** Loads the first page again, in the order chosen. */
    suspend fun load() {
        val generation = ++generation
        phase = Phase.Loading
        moreFailed = false
        try {
            val page = fetch(null)
            if (generation != this.generation) return
            items = page.items
            next = page.next
            phase = Phase.Loaded
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (generation != this.generation) return
            phase = Phase.Failed(e)
        }
    }

    /** Lists the comments in another order, from the top. */
    suspend fun choose(order: CommentOrder) {
        if (order == this.order) return
        this.order = order
        items = emptyList()
        replies.clear()
        load()
    }

    /** Loads the page after the loaded ones, one at a time. */
    suspend fun loadMore() {
        val cursor = next ?: return
        if (phase != Phase.Loaded) return
        val generation = generation
        phase = Phase.LoadingMore
        moreFailed = false
        try {
            val page = fetch(cursor)
            if (generation != this.generation) return
            // A site that shifts as people post can repeat a comment.
            val known = items.map { it.id }.toSet()
            items = items + page.items.filter { it.id !in known }
            next = page.next
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (generation != this.generation) return
            moreFailed = true
        }
        phase = Phase.Loaded
    }

    /** Loads a comment's replies, or more of them. */
    suspend fun loadReplies(comment: Comment) {
        var earlier: List<Comment> = emptyList()
        val cursor: String?
        when (val now = replies[comment.id]) {
            Replies.Loading -> return
            is Replies.Loaded -> {
                cursor = now.next ?: return
                earlier = now.items
            }
            Replies.Failed, null -> cursor = null
        }
        if (earlier.isEmpty()) replies[comment.id] = Replies.Loading
        try {
            val page = app.servers.withSession(chapter.serverId) {
                it.commentReplies(chapter.source, chapter.chapterId, comment.id, cursor)
            }
            replies[comment.id] = Replies.Loaded(earlier + page.items, page.next)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            replies[comment.id] = if (earlier.isEmpty()) Replies.Failed else Replies.Loaded(earlier, cursor)
        }
    }

    fun closeReplies(comment: Comment) {
        replies.remove(comment.id)
    }

    private suspend fun fetch(cursor: String?): CommentPage {
        val order = order
        return app.servers.withSession(chapter.serverId) { it.comments(chapter.source, chapter.chapterId, order, cursor) }
    }

    companion object {
        /** The sites found to show comments, so the next chapter of one knows before it has asked. */
        private var supporting: Set<String> = emptySet()

        /** A link from a site, followed only when it's HTTPS, as the server promises. */
        fun safeLink(text: String): String? {
            val uri = runCatching { Uri.parse(text) }.getOrNull() ?: return null
            return text.takeIf { uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() }
        }
    }
}

/** People whose comments you've hidden, by site, kept on this device only. */
class HiddenCommenters(context: Context) {
    private val prefs = context.getSharedPreferences("reader.hiddenCommenters", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val all: StateFlow<Map<String, Set<String>>> = state

    private fun read(): Map<String, Set<String>> =
        prefs.all.mapNotNull { (key, value) -> (value as? Set<*>)?.let { key to it.filterIsInstance<String>().toSet() } }.toMap()

    fun isHidden(name: String, source: String): Boolean = name in state.value[source].orEmpty()

    fun setHidden(hidden: Boolean, name: String, source: String) {
        val now = state.value[source].orEmpty()
        val updated = if (hidden) now + name else now - name
        prefs.edit().putStringSet(source, updated).apply()
        state.value = state.value + (source to updated)
    }
}

val AppContainer.hiddenCommenters: HiddenCommenters get() = single { HiddenCommenters(it.context) }
