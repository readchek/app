package page.chek.app.library

import kotlinx.serialization.Serializable
import page.chek.app.data.api.PublicationKind
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingContent
import page.chek.app.reader.ReadingItem
import page.chek.app.reader.SavedPosition
import java.io.File

/** A book or comic on this device. Its file and cover live in `books/<id>/`. */
@Serializable
data class Book(
    val id: String,
    val title: String,
    val authors: String = "",
    val seriesTitle: String? = null,
    val seriesPosition: Double? = null,
    /** The file's extension, e.g. `epub` or `cbz`, which the reader opens it by. */
    val format: String,
    val kind: PublicationKind,
    val addedAt: Long = System.currentTimeMillis(),
    val fileName: String,
    val fileSize: Long = 0,
    val hasCover: Boolean = false,
) {
    val ref: PublicationRef.Local get() = PublicationRef.Local(id)

    fun folder(root: File) = File(root, id)
    fun file(root: File) = File(folder(root), fileName)
    fun coverFile(root: File): File? = if (hasCover) File(folder(root), COVER_NAME) else null

    fun readingItem(root: File, position: SavedPosition?) = ReadingItem(
        ref = ref,
        title = title,
        subtitle = authors.ifEmpty { null },
        kind = kind,
        content = ReadingContent.LocalFile(file(root), format),
        startLocator = position?.locator,
        series = seriesTitle,
        seriesKey = seriesTitle?.let { "local/series/$it" },
    )

    companion object {
        const val COVER_NAME = "cover.jpg"
    }
}

@Serializable
internal data class StoredLibrary(val version: Int = 1, val books: List<Book> = emptyList())
