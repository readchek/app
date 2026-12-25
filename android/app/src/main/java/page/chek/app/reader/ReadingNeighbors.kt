package page.chek.app.reader

import kotlinx.coroutines.withTimeoutOrNull
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.publication
import page.chek.app.data.api.publications
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.sourceChapters
import page.chek.app.sources.readingItem

/** What comes before and after: chapters of a site's series, or books of a server series. */
data class ReadingNeighbors(
    val previous: ReadingItem?,
    val next: ReadingItem?,
    val isChapters: Boolean,
    /** Every chapter of a site's series, in reading order, for the chapters list. */
    val chapters: List<ReadingItem> = emptyList(),
) {
    companion object {
        val None = ReadingNeighbors(null, null, false)

        /** Gives up after a few seconds, since a book waits for this before it opens. */
        suspend fun find(app: AppContainer, item: ReadingItem): ReadingNeighbors = runCatching {
            withTimeoutOrNull(6_000) {
                when (val content = item.content) {
                    is ReadingContent.ServerPublication -> series(app, item, content)
                    is ReadingContent.SourceChapter -> chapters(app, item, content.chapter)
                    is ReadingContent.LocalFile -> None
                }
            }
        }.getOrNull() ?: None

        private suspend fun series(app: AppContainer, item: ReadingItem, content: ReadingContent.ServerPublication): ReadingNeighbors {
            val client = app.servers.client(content.serverId) ?: return None
            val seriesId = client.publication(content.publicationId).series.id
            val all = mutableListOf<ChekApi.PublicationSummary>()
            var cursor: String? = null
            // A series long enough to need more than this is read from its own screen.
            var pages = 0
            do {
                val page = client.publications(seriesId, cursor)
                all += page.items
                cursor = page.nextCursor
            } while (cursor != null && ++pages < 40)
            val index = all.indexOfFirst { it.id == content.publicationId }
            if (index < 0) return None
            fun neighbor(publication: ChekApi.PublicationSummary?) = publication?.takeIf { it.available }?.let {
                val ref = PublicationRef.Server(content.serverId, it.id)
                ReadingItem(
                    ref = ref,
                    title = it.title,
                    subtitle = it.series.title,
                    kind = it.kind,
                    content = ReadingContent.ServerPublication(content.serverId, it.id, it.format, it.pageCount),
                    startLocator = app.progress.position(ref.storageKey)?.locator,
                    series = item.series ?: it.series.title,
                    seriesKey = item.seriesKey,
                )
            }
            return ReadingNeighbors(neighbor(all.getOrNull(index - 1)), neighbor(all.getOrNull(index + 1)), isChapters = false)
        }

        private suspend fun chapters(app: AppContainer, item: ReadingItem, chapter: SourceChapterRef): ReadingNeighbors {
            val client = app.servers.client(chapter.serverId) ?: return None
            val list = client.sourceChapters(chapter.source, chapter.seriesId)
            // A chapter opened in another group's release is found by any of its releases.
            val index = list.indexOfFirst { found -> found.allReleases.any { it.id == chapter.chapterId } }
            if (index < 0) return None
            fun neighbor(found: SourceChapter?): ReadingItem? = found?.let {
                val ref = chapter.copy(chapterId = it.id, chapterTitle = it.displayTitle)
                if (ref.chapterId == chapter.chapterId) item else app.readingItem(ref)
            }
            return ReadingNeighbors(
                neighbor(list.getOrNull(index - 1)),
                neighbor(list.getOrNull(index + 1)),
                isChapters = true,
                chapters = list.mapNotNull { neighbor(it) },
            )
        }
    }
}

