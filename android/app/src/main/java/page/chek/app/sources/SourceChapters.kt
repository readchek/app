package page.chek.app.sources

import page.chek.app.AppContainer
import page.chek.app.data.api.Locator
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.SourceSeries
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingContent
import page.chek.app.reader.ReadingItem
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.SourceChapterRef
import page.chek.app.reader.progress

/** The reference the reader opens a chapter by. */
fun chapterRef(account: String, source: String, seriesId: String, seriesTitle: String, isRightToLeft: Boolean, coverPath: String?, chapter: SourceChapter) =
    SourceChapterRef(
        serverId = account,
        source = source,
        seriesId = seriesId,
        seriesTitle = seriesTitle,
        chapterId = chapter.id,
        chapterTitle = chapter.displayTitle,
        isRightToLeft = isRightToLeft,
        seriesCoverPath = coverPath,
    )

fun chapterRef(account: String, source: String, series: SourceSeries, chapter: SourceChapter) =
    chapterRef(account, source, series.id, series.title, series.readingDirection == "rtl", series.coverUrl, chapter)

/** What the reader needs to open a site's chapter, starting where you left it. */
fun AppContainer.readingItem(ref: SourceChapterRef): ReadingItem {
    val saved = progress.position(ref.ref.storageKey)?.locator
    // Offline, a downloaded copy reads in place of the site. Online the site
    // is read, which keeps the chapter's neighbors and reading direction.
    val local = chapterDownloads.localCopy(ref.serverId, ref.source, ref.chapterId)
        ?.takeIf { !chapterDownloads.isOnline() }
    return ReadingItem(
        ref = ref.ref,
        title = ref.chapterTitle,
        subtitle = ref.seriesTitle,
        kind = sourceFormats.kind(ref.source, ref.serverId),
        content = local?.let { (file, format) -> ReadingContent.LocalFile(file, format, ref.isRightToLeft) } ?: ReadingContent.SourceChapter(ref),
        // A chapter marked finished by hand has no real place in it.
        startLocator = saved?.takeIf { it.href.isNotEmpty() },
        series = ref.seriesTitle,
        seriesKey = "source/${ref.serverId}/${ref.source}/${ref.seriesId}",
        chapter = ref,
    )
}

/** A chapter's status: read in any of its releases, it's read. */
fun AppContainer.status(account: String, source: String, chapter: SourceChapter): ReadingStatus {
    val positions = progress.positions.value
    val position = chapter.allReleases.firstNotNullOfOrNull { positions[PublicationRef.Source(account, source, it.id).storageKey] }
    return ReadingStatus.of(position)
}

/** Marks a chapter finished without opening it. */
fun AppContainer.markFinished(account: String, source: String, chapter: SourceChapter) {
    progress.save(
        PublicationRef.Source(account, source, chapter.id).storageKey,
        SavedPosition(Locator(href = "", locations = Locator.Locations(totalProgression = 1.0)), progression = 1.0, title = chapter.displayTitle),
    )
}

fun AppContainer.markUnread(account: String, source: String, chapter: SourceChapter) {
    chapter.allReleases.forEach { progress.remove(PublicationRef.Source(account, source, it.id).storageKey) }
}
