package page.chek.app.data.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The shapes the Chek server sends, from its `openapi.yaml`, covering only
 * what the app reads. Each feature adds its own models beside the calls
 * that use them (see `ChekClient+*.kt`).
 */
object ChekApi {
    @Serializable
    data class Session(val token: String, val user: User)

    @Serializable
    data class User(val id: Long, val name: String, val role: String? = null) {
        val isAdmin: Boolean get() = role == "admin"
    }

    @Serializable
    data class Library(val id: Long, val name: String)

    @Serializable
    data class Series(
        val id: Long,
        val libraryId: Long,
        val title: String,
        val publicationCount: Long,
        val coverPublicationId: Long? = null,
    )

    @Serializable
    data class SeriesReference(val id: Long, val title: String)

    @Serializable
    data class PublicationSummary(
        val id: Long,
        val series: SeriesReference,
        val title: String,
        val numberLabel: String? = null,
        val format: String,
        val pageCount: Int? = null,
        val available: Boolean = true,
        val hasCover: Boolean = false,
    ) {
        val kind: PublicationKind get() = PublicationKind.fromServerFormat(format)
    }

    @Serializable
    data class Progress(
        val revision: Long,
        val locator: Locator? = null,
        val device: String? = null,
        val updatedAt: String? = null,
    )

    @Serializable
    data class ContinueReadingItem(val publication: PublicationSummary, val progress: Progress)

    @Serializable
    data class PageInfo(val index: Int, val mediaType: String)

    /** One page of a listing, with the cursor for the next one. */
    @Serializable
    data class Page<T>(val items: List<T>, val nextCursor: String? = null)

    @Serializable
    data class Items<T>(val items: List<T>)

    @Serializable
    data class ErrorBody(val code: String, val message: String)

    @Serializable
    data class ProgressConflict(val current: Progress)
}

/**
 * A reading position, as Chek Reader's Readium-compatible JSON. Kept as
 * the server sends it so positions written by iOS and the web survive a
 * round trip through Android untouched.
 */
@Serializable
data class Locator(
    val href: String,
    val type: String = "",
    val title: String? = null,
    val locations: Locations = Locations(),
    val text: JsonObject? = null,
) {
    @Serializable
    data class Locations(
        val fragments: List<String>? = null,
        val progression: Double? = null,
        val totalProgression: Double? = null,
        val position: Int? = null,
        val otherLocations: JsonObject? = null,
    )
}

/** What a publication is, which decides how it's read. */
enum class PublicationKind {
    Book, Comic, Pdf, Text;

    companion object {
        fun fromServerFormat(format: String): PublicationKind = when (format.lowercase()) {
            "epub", "mobi", "azw3", "fb2" -> Book
            "pdf" -> Pdf
            "txt", "md", "markdown", "text" -> Text
            else -> Comic
        }
    }
}
