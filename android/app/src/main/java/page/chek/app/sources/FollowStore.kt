package page.chek.app.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.data.StoreFiles
import page.chek.app.data.api.ChapterOrder
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.SourceSeries
import page.chek.app.data.api.sourceChapterPage
import page.chek.app.data.api.sourceDate
import page.chek.app.data.servers.ServerStore
import page.chek.app.data.servers.withSession
import page.chek.app.reader.ProgressStore
import page.chek.app.reader.progress
import java.io.File

/** A chapter that turned up after you last looked at its series. */
@Serializable
data class NewChapter(
    val id: String,
    val title: String,
    val published: String? = null,
    val foundAt: Long = System.currentTimeMillis(),
)

/** A series you follow from a site. */
@Serializable
data class FollowedSeries(
    val serverId: String,
    val source: String,
    val seriesId: String,
    val title: String,
    val coverPath: String? = null,
    val isRightToLeft: Boolean = false,
    /** How many releases the series listed when you last looked. */
    val chapterCount: Int = 0,
    val followedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    val unseen: List<NewChapter> = emptyList(),
) {
    val key: String get() = key(serverId, source, seriesId)

    companion object {
        fun key(server: String, source: String, series: String) = "$server/$source/$series"
    }
}

@Serializable
private data class StoredFollows(val version: Int = 1, val follows: List<FollowedSeries> = emptyList())

/** What one check found new in a series, for notifications. */
data class FoundChapters(val follow: FollowedSeries, val count: Int)

/**
 * Owns the series you follow: following, unfollowing and checking them for
 * new chapters. Kept as versioned JSON in the app's files.
 */
class FollowStore(
    private val context: android.content.Context,
    private val servers: ServerStore,
    private val progress: ProgressStore,
) {
    private val file = File(context.filesDir, "follows.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // One writer, so saves land in the order they were made.
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val _follows = MutableStateFlow(
        runCatching { ChekJson.decodeFromString<StoredFollows>(file.readText()).follows }.getOrDefault(emptyList())
    )
    val follows: StateFlow<List<FollowedSeries>> = _follows.asStateFlow()

    init {
        // Asked again each launch, which keeps the existing schedule.
        if (_follows.value.isNotEmpty()) FollowRefresh.schedule(context)
    }

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()
    private var lastCheck = 0L

    /** New chapters across every followed series, for a badge. */
    val newChapterCount: StateFlow<Int> = _follows
        .map { list -> list.sumOf { it.unseen.size } }
        .stateIn(scope, SharingStarted.Eagerly, _follows.value.sumOf { it.unseen.size })

    fun followed(server: String, source: String, series: String): FollowedSeries? =
        _follows.value.firstOrNull { it.key == FollowedSeries.key(server, source, series) }

    /**
     * Follows a series that lists [count] releases now, so only later ones
     * count as new. Returns whether it's the first series followed, which
     * is when asking to notify first means something.
     */
    fun follow(series: SourceSeries, count: Int, server: String, source: String): Boolean {
        if (followed(server, source, series.id) != null) return false
        val isFirst = _follows.value.isEmpty()
        update {
            it + FollowedSeries(
                serverId = server,
                source = source,
                seriesId = series.id,
                title = series.title,
                coverPath = series.coverUrl,
                isRightToLeft = series.readingDirection == "rtl",
                chapterCount = count,
                lastCheckedAt = System.currentTimeMillis(),
            )
        }
        FollowRefresh.schedule(context)
        return isFirst
    }

    fun unfollow(key: String) {
        update { list -> list.filterNot { it.key == key } }
        if (_follows.value.isEmpty()) FollowRefresh.cancel(context)
    }

    /** Notes that you've seen the series' chapters, so none count as new. */
    fun didOpen(server: String, source: String, series: SourceSeries, count: Int) {
        val key = FollowedSeries.key(server, source, series.id)
        update { list ->
            list.map {
                if (it.key != key) it else it.copy(
                    unseen = emptyList(),
                    chapterCount = maxOf(count, it.chapterCount),
                    title = series.title,
                    coverPath = series.coverUrl ?: it.coverPath,
                    lastCheckedAt = System.currentTimeMillis(),
                )
            }
        }
    }

    /** Notes that you've seen one new chapter, as when opening it from Updates. */
    fun markSeen(key: String, chapterId: String) = update { list ->
        list.map { if (it.key == key) it.copy(unseen = it.unseen.filterNot { c -> c.id == chapterId }) else it }
    }

    fun markAllSeen() = update { list -> list.map { it.copy(unseen = emptyList()) } }

    /**
     * Asks each followed series' site for its newest chapters and notes the
     * ones you haven't seen. Skipped when checked in the last 15 minutes,
     * since every check is a request to the site per series.
     */
    suspend fun checkForNewChapters(force: Boolean = false): List<FoundChapters> {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < 15 * 60 * 1000) return emptyList()
        // The background worker and pull to refresh can both start a check; only one runs.
        if (!_isChecking.compareAndSet(expect = false, update = true)) return emptyList()
        lastCheck = now
        val found = mutableListOf<FoundChapters>()
        try {
            for (follow in _follows.value) {
                if (!servers.isSignedIn(follow.serverId)) continue
                val page = runCatching {
                    servers.withSession(follow.serverId) {
                        it.sourceChapterPage(follow.source, follow.seriesId, ChapterOrder.NewestFirst, limit = 50)
                    }
                }.getOrNull() ?: continue
                val fresh = freshChapters(follow, page.items, page.total)
                // Applied to the series as it is now, since it may have been opened or unfollowed during the request.
                update { list ->
                    list.map {
                        if (it.key != follow.key) it else it.copy(
                            unseen = it.unseen + fresh.filter { chapter -> it.unseen.none { seen -> seen.id == chapter.id } },
                            chapterCount = maxOf(page.total, it.chapterCount),
                            lastCheckedAt = System.currentTimeMillis(),
                        )
                    }
                }
                val updated = followed(follow.serverId, follow.source, follow.seriesId) ?: continue
                if (fresh.isNotEmpty()) found += FoundChapters(updated, fresh.size)
            }
        } finally {
            _isChecking.value = false
        }
        return found
    }

    /**
     * The chapters beyond the count you saw that you haven't opened. Counts
     * are of releases, so a chapter is new only when all its releases fit
     * in what's new; by date when the site gives dates, since another
     * group's take on an old chapter isn't a new chapter.
     */
    private fun freshChapters(follow: FollowedSeries, newestFirst: List<SourceChapter>, total: Int): List<NewChapter> {
        if (total <= follow.chapterCount) return emptyList()
        val prefix = "source/${follow.serverId}/${follow.source}/"
        val opened = progress.positions.value.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
        val known = follow.unseen.map { it.id }.toSet()
        val since = follow.lastCheckedAt ?: follow.followedAt
        val hasDates = newestFirst.any { it.publishedAt != null }
        val candidates = if (hasDates) {
            newestFirst.filter { chapter ->
                val dates = chapter.allReleases.mapNotNull { sourceDate(it.published) }
                dates.isNotEmpty() && dates.all { it.toEpochMilli() > since }
            }
        } else {
            var budget = total - follow.chapterCount
            newestFirst.takeWhile { chapter ->
                val releases = maxOf(chapter.releases?.size ?: 1, 1)
                (budget >= releases).also { budget -= releases }
            }
        }
        return candidates
            .filter { chapter -> chapter.allReleases.none { it.id in opened } && chapter.id !in known }
            .map { NewChapter(it.id, it.displayTitle, it.published) }
    }

    /** Waits for every save made so far, as before a background check lets the process go. */
    suspend fun saved() = kotlinx.coroutines.withContext(writer) {}

    private fun update(change: (List<FollowedSeries>) -> List<FollowedSeries>) {
        // The background check and the screens both change follows, so the change is applied atomically.
        _follows.update(change)
        scope.launch(writer) {
            runCatching { StoreFiles.write(file, ChekJson.encodeToString(StoredFollows.serializer(), StoredFollows(follows = _follows.value))) }
        }
    }
}

val AppContainer.follows: FollowStore get() = single { FollowStore(it.context, it.servers, it.progress) }

/** How many new chapters the series you follow have, for a badge on Home or Updates. */
fun AppContainer.newChapterCount(): StateFlow<Int> = follows.newChapterCount
