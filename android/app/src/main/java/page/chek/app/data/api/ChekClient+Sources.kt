package page.chek.app.data.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

// Extensions run on the server, sandboxed. The app only lists them and
// reads what they find, through the server. Shapes follow `openapi.yaml`.

/** An extension you've installed, which is a site you can browse. */
@Serializable
data class InstalledExtension(
    val id: String,
    val name: String,
    val version: String,
    val repositoryId: Long,
    val sites: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    /** False while it came from your own repository and the admin allows only the allow list. */
    val usable: Boolean = true,
    /** The newest version the repository lists that the server runs, when it's newer. */
    val update: String? = null,
    val blockedUpdate: BlockedUpdate? = null,
    /** What its chapters come in: `images`, `epub` or `pdf`. Older servers leave it out. */
    val formats: List<String>? = null,
    /** The orders its comments come in, when its site has them. */
    val comments: List<String>? = null,
)

/** A version of an extension that needs a newer Chek server. */
@Serializable
data class BlockedUpdate(val version: String, val minServer: String)

/** An extension a repository offers. */
@Serializable
data class AvailableExtension(
    val repositoryId: Long,
    val id: String,
    val name: String,
    val version: String,
    val sites: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val installedVersion: String? = null,
    val supported: Boolean? = null,
    val minServer: String? = null,
) {
    val isSupported: Boolean get() = supported != false

    /** Unique across repositories, which can each offer the same id. */
    val listingId: String get() = "$repositoryId/$id"
}

@Serializable
data class ExtensionRepository(
    val id: Long,
    val url: String,
    val name: String? = null,
    val allowListed: Boolean = false,
    val usable: Boolean = true,
    val extensionCount: Int = 0,
    val fetchedAt: String? = null,
    val fetchError: String? = null,
    val hasCredentials: Boolean? = null,
) {
    val displayName: String get() = name ?: url
}

/** Server-wide settings everyone can read and only an admin changes. */
@Serializable
data class ServerSettings(val allowAnyRepository: Boolean = false)

/** A series as a site lists it in search. */
@Serializable
data class SourceSeriesItem(
    val id: String,
    val title: String,
    /** A path on the server that serves the image. */
    val coverUrl: String? = null,
    val contentRating: String? = null,
) {
    /** Erotica and pornographic series are only for adults, and marked on covers. */
    val isMature: Boolean get() = contentRating == "erotica" || contentRating == "pornographic"
}

@Serializable
data class SourceSearchPage(val items: List<SourceSeriesItem>, val hasMore: Boolean = false)

@Serializable
data class SourceSeries(
    val id: String,
    val title: String,
    val summary: String? = null,
    val coverUrl: String? = null,
    val contributors: List<Contributor> = emptyList(),
    /** `ltr`, `rtl` or `ttb`, when the site knows. */
    val readingDirection: String? = null,
    /** `ongoing`, `completed`, `hiatus` or `cancelled`, when the site knows. */
    val status: String? = null,
    val year: Int? = null,
    val tags: List<String>? = null,
    val contentRating: String? = null,
) {
    @Serializable
    data class Contributor(val name: String, val role: String = "")
}

/** One group's release of a chapter. */
@Serializable
data class SourceRelease(
    val id: String,
    val title: String,
    val number: String? = null,
    val published: String? = null,
    val language: String? = null,
    val releaseGroup: String? = null,
    val official: Boolean? = null,
)

/**
 * A chapter: the fields of the release the server picked for it, and
 * every release of it with that one first.
 */
@Serializable
data class SourceChapter(
    val id: String,
    val title: String,
    /** As the site writes it, such as "12" or "Vol. 2". */
    val number: String? = null,
    val published: String? = null,
    val releaseGroup: String? = null,
    val official: Boolean? = null,
    val releases: List<SourceRelease>? = null,
) {
    /** Every release of the chapter, the picked one first. */
    val allReleases: List<SourceRelease>
        get() = releases ?: listOf(SourceRelease(id, title, number, published, null, releaseGroup, official))

    /** The chapter as told by one of its releases, as when you choose another group's. */
    fun picking(release: SourceRelease): SourceChapter = SourceChapter(
        id = release.id,
        title = release.title,
        number = release.number,
        published = release.published,
        releaseGroup = release.releaseGroup,
        official = release.official,
        releases = listOf(release) + allReleases.filter { it.id != release.id },
    )

    val publishedAt: Instant? get() = sourceDate(published)

    /** "Chapter 12: Title", without repeating the number a title already has. */
    val displayTitle: String
        get() {
            val number = number?.takeIf { it.isNotBlank() } ?: return title.ifBlank { "Chapter" }
            if (title.isBlank()) return "Chapter $number"
            return if (title.contains(number, ignoreCase = true)) title else "Chapter $number: $title"
        }
}

/** One page of a series' chapters, counted from the oldest or the newest. */
@Serializable
data class SourceChapterPage(
    val items: List<SourceChapter>,
    val offset: Int = 0,
    val nextOffset: Int? = null,
    /** How many releases the series has. */
    val total: Int = 0,
    val chapterCount: Int? = null,
    /** The release group you prefer for this series. */
    val preferredGroup: String? = null,
)

/** One image of a chapter read as pages. */
@Serializable
data class SourcePage(
    val index: Int,
    /** A path on this server that serves the image; resolve it with [sourceImageUrl]. */
    val url: String,
)

/** A chapter that's one file, such as a book. */
@Serializable
data class RemoteFile(
    val id: String,
    val mediaType: String,
    /** A path on the server that serves the file. */
    val url: String,
    val size: Long? = null,
    val fileName: String? = null,
)

/** The terms an openly licensed publication comes with. */
@Serializable
data class Rights(
    val license: String? = null,
    val licenseUrl: String? = null,
    val attribution: String? = null,
    val sourceUrl: String? = null,
)

/** How to read one chapter: its pages (`images`), or a file (`epub`, `pdf`). */
@Serializable
data class SourceChapterContent(
    val format: String,
    val pages: List<SourcePage>? = null,
    val file: RemoteFile? = null,
    val rights: Rights? = null,
)

/** Which end of a series a page of chapters counts from. */
enum class ChapterOrder(val query: String) { OldestFirst("asc"), NewestFirst("desc") }

/** A site's date, however it wrote it: full timestamp or a bare day. */
fun sourceDate(text: String?): Instant? {
    if (text.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(text) }.getOrNull()
        ?: runCatching { LocalDate.parse(text).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
}

// Calls.

/** Extensions you've installed on this server. */
suspend fun ChekClient.installedExtensions(): List<InstalledExtension> =
    get<ChekApi.Items<InstalledExtension>>("api/v1/me/extensions").items

/** Extensions every repository the server reads offers. */
suspend fun ChekClient.availableExtensions(): List<AvailableExtension> =
    get<ChekApi.Items<AvailableExtension>>("api/v1/extensions").items

suspend fun ChekClient.extensionRepositories(): List<ExtensionRepository> =
    get<ChekApi.Items<ExtensionRepository>>("api/v1/extension-repositories").items

/** Has the server read a repository's index again. */
suspend fun ChekClient.refreshRepository(repository: Long) =
    sendEmpty(request(url("api/v1/extension-repositories/$repository/refresh")).post(ByteArray(0).toRequestBody()).build())

@Serializable
private data class AddRepositoryBody(val url: String, val credentials: kotlinx.serialization.json.JsonObject? = null)

/**
 * Adds a repository by what was typed: its address, the folder holding
 * its `index.json`, or `github:owner/repo`. The server reads it first.
 */
suspend fun ChekClient.addRepository(address: String, credentials: kotlinx.serialization.json.JsonObject? = null): ExtensionRepository =
    post("api/v1/extension-repositories", AddRepositoryBody(address, credentials))

/**
 * Replaces how the server signs in to a private repository, or removes it
 * with null. The server reads the index with the new details first.
 */
suspend fun ChekClient.setRepositoryCredentials(repository: Long, credentials: kotlinx.serialization.json.JsonObject?): ExtensionRepository =
    patch(
        "api/v1/extension-repositories/$repository",
        kotlinx.serialization.json.buildJsonObject { put("credentials", credentials ?: kotlinx.serialization.json.JsonNull) },
    )

/** Removes a repository and every extension installed from it. */
suspend fun ChekClient.removeRepository(repository: Long) = delete("api/v1/extension-repositories/$repository")

/** Server settings, or null from a server older than them. */
suspend fun ChekClient.serverSettings(): ServerSettings? = runCatching { get<ServerSettings>("api/v1/settings") }.getOrNull()

suspend fun ChekClient.saveServerSettings(settings: ServerSettings): ServerSettings = put("api/v1/settings", settings)

@Serializable
private data class InstallBody(val repositoryId: Long)

/** Installs an extension from a repository, or updates it when it's installed. */
suspend fun ChekClient.installExtension(id: String, repository: Long): InstalledExtension =
    put("api/v1/me/extensions/$id", InstallBody(repository))

suspend fun ChekClient.uninstallExtension(id: String) = delete("api/v1/me/extensions/$id")

/** One page (from 1) of a site's series matching [query], or what it shows first when blank. */
suspend fun ChekClient.searchSource(source: String, query: String, page: Int): SourceSearchPage {
    val q = query.trim().take(200).ifEmpty { null }
    return get("api/v1/me/extensions/$source/search", mapOf("page" to page.toString(), "q" to q))
}

/** A site's series details. */
suspend fun ChekClient.sourceSeries(source: String, seriesId: String): SourceSeries =
    get("api/v1/me/extensions/$source/series", mapOf("seriesId" to seriesId))

/**
 * One page of a series' chapters, [limit] from [offset], counted from the
 * end [order] names. [refresh] asks the server to read the site again.
 */
suspend fun ChekClient.sourceChapterPage(
    source: String,
    seriesId: String,
    order: ChapterOrder,
    offset: Int = 0,
    limit: Int = 100,
    refresh: Boolean = false,
): SourceChapterPage = get(
    "api/v1/me/extensions/$source/chapters",
    mapOf(
        "seriesId" to seriesId,
        "order" to order.query,
        "offset" to offset.toString(),
        "limit" to limit.toString(),
        "refresh" to if (refresh) "true" else null,
    ),
)

/**
 * Every chapter of a series, oldest first, which is reading order: the
 * reader finds next and previous by position in this list.
 */
suspend fun ChekClient.sourceChapters(source: String, seriesId: String): List<SourceChapter> {
    val chapters = mutableListOf<SourceChapter>()
    var offset = 0
    while (true) {
        val page = sourceChapterPage(source, seriesId, ChapterOrder.OldestFirst, offset, 500)
        chapters += page.items
        val next = page.nextOffset ?: (offset + page.items.size).takeIf { it < page.total }
        // Offsets count releases, which a chapter can have several of.
        if (next == null || next <= offset || page.items.isEmpty()) break
        offset = next
    }
    // Without nextOffset the next offset is a guess in chapters, not releases, so pages can overlap.
    return chapters.distinctBy { it.id }
}

/** Makes a release group's version of each chapter the one picked, or clears it with null. */
suspend fun ChekClient.setReleaseGroup(source: String, seriesId: String, group: String?) {
    val body = buildJsonObject {
        put("seriesId", seriesId)
        if (group != null) put("releaseGroup", group) else put("releaseGroup", JsonNull)
    }
    sendEmpty(request(url("api/v1/me/extensions/$source/release-group")).put(body.toString().toRequestBody(ChekClient.JSON)).build())
}

/** The images of a chapter read as pages, in order. Each [SourcePage.url] goes through [sourceImageUrl]. */
suspend fun ChekClient.sourcePages(source: String, chapterId: String): List<SourcePage> =
    get<ChekApi.Items<SourcePage>>("api/v1/me/extensions/$source/pages", mapOf("chapterId" to chapterId))
        .items.sortedBy { it.index }

/** How to read a chapter: its pages, or the file it is. */
suspend fun ChekClient.sourceChapterContent(source: String, chapterId: String): SourceChapterContent {
    val content: SourceChapterContent = get("api/v1/me/extensions/$source/content", mapOf("chapterId" to chapterId))
    return content.copy(pages = content.pages?.sortedBy { it.index })
}

/**
 * The server path of a chapter that's one file (EPUB or PDF), to download
 * with [sourceImageUrl] and the bearer token. The contract has no HTML
 * content route: text chapters come as EPUB files. Throws
 * [ChekError.InvalidResponse] for a chapter read as pages; use
 * [sourcePages] for those.
 */
suspend fun ChekClient.sourceContent(source: String, chapterId: String): String =
    sourceChapterContent(source, chapterId).file?.url ?: throw ChekError.InvalidResponse

/**
 * The URL of an image or file a source route returned, which is a path on
 * this server. A path that leaves the server resolves to an unreachable
 * one instead, since requests carry the session token.
 */
fun ChekClient.sourceImageUrl(path: String): HttpUrl {
    val resolved = if (path.startsWith("/") && !path.startsWith("//")) baseUrl.resolve(path) else null
    return resolved?.takeIf { it.scheme == baseUrl.scheme && it.host == baseUrl.host && it.port == baseUrl.port }
        ?: url("api/v1/invalid-image")
}
