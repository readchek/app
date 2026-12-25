package page.chek.app.reader

import page.chek.app.data.api.ChekClient

// TEMPORARY: the sites worker is writing the real calls in
// data/api/ChekClient+Sources.kt. Until they land, source chapters fail to
// open with a clear message instead of not compiling.

/** A page of a source chapter, as the sites worker's `SourcePage`. */
internal data class SourcePageStub(val url: String)

/** A chapter in a source series, as the sites worker's chapter model. */
internal data class SourceChapterStub(val id: String, val title: String)

// TODO: replace with `client.sourcePages(source, chapterId).map { SourcePageStub(it.url) }`.
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun ChekClient.sourcePagesStub(source: String, chapterId: String): List<SourcePageStub> =
    throw UnsupportedOperationException("Reading site chapters isn't available in this build yet.")

// TODO: replace with `client.sourceContent(source, chapterId)`, the chapter's HTML.
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun ChekClient.sourceContentStub(source: String, chapterId: String): String =
    throw UnsupportedOperationException("Reading site chapters isn't available in this build yet.")

// TODO: replace with `client.sourceChapters(source, seriesId)`, in reading order.
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun ChekClient.sourceChaptersStub(source: String, seriesId: String): List<SourceChapterStub> = emptyList()

// TODO: replace with the sites worker's `commentSummary(source, chapterId)?.count`.
@Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
internal suspend fun ChekClient.commentCountStub(source: String, chapterId: String): Int? = null
