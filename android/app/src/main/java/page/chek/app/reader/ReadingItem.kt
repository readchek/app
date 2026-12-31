package page.chek.app.reader

import kotlinx.serialization.Serializable
import page.chek.app.data.api.Locator
import page.chek.app.data.api.PublicationKind
import java.io.File

/** Which publication is open, as a stable key for positions and settings. */
sealed interface PublicationRef {
    val storageKey: String
    val serverId: String?

    data class Local(val bookId: String) : PublicationRef {
        override val storageKey get() = "local/$bookId"
        override val serverId: String? get() = null
    }

    data class Server(override val serverId: String, val publicationId: Long) : PublicationRef {
        override val storageKey get() = "server/$serverId/$publicationId"

        companion object {
            /** The publication a [storageKey] names, or null when it names something else. */
            fun fromStorageKey(key: String): Server? {
                val parts = key.split('/')
                if (parts.size != 3 || parts[0] != "server" || parts[1].isEmpty()) return null
                return Server(parts[1], parts[2].toLongOrNull() ?: return null)
            }
        }
    }

    data class Source(override val serverId: String, val source: String, val chapterId: String) : PublicationRef {
        override val storageKey get() = "source/$serverId/$source/$chapterId"
    }
}

/**
 * A chapter from a site, read through a server's extension. Kept beside its
 * saved place too, so Home can show and reopen it as iOS's SourceReadingState does.
 */
@Serializable
data class SourceChapterRef(
    val serverId: String,
    val source: String,
    val seriesId: String,
    val seriesTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val isRightToLeft: Boolean = false,
    val seriesCoverPath: String? = null,
) {
    val ref get() = PublicationRef.Source(serverId, source, chapterId)
}

/** Where the reader gets a publication's bytes or pages. */
sealed interface ReadingContent {
    /** A file on this device; [format] is its extension, e.g. `epub` or `cbz`. */
    data class LocalFile(
        val file: File,
        val format: String,
        /** For a downloaded chapter, which keeps its site's reading direction offline. */
        val isRightToLeft: Boolean = false,
    ) : ReadingContent

    /** A publication on a Chek server, streamed page by page or as a file. */
    data class ServerPublication(
        val serverId: String,
        val publicationId: Long,
        val format: String,
        val pageCount: Int?,
    ) : ReadingContent

    /** A chapter of a site's series, read through the server's extension. */
    data class SourceChapter(val chapter: SourceChapterRef) : ReadingContent
}

/** Everything the reader needs to open something. */
data class ReadingItem(
    val ref: PublicationRef,
    val title: String,
    val subtitle: String? = null,
    val kind: PublicationKind,
    val content: ReadingContent,
    val startLocator: Locator? = null,
    val startsAtEnd: Boolean = false,
    val series: String? = null,
    /** Series-wide key, so settings like reading direction carry across chapters. */
    val seriesKey: String? = null,
    /** The site chapter this is, also when a downloaded copy is read in its place. */
    val chapter: SourceChapterRef? = (content as? ReadingContent.SourceChapter)?.chapter,
) {
    val settingsKey: String get() = seriesKey ?: ref.storageKey
}
