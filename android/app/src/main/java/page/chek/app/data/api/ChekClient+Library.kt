package page.chek.app.data.api

import kotlinx.serialization.Serializable

// Server library calls more than one area uses: Home, Shared, Search, Reader.

suspend fun ChekClient.series(library: Long, cursor: String?): ChekApi.Page<ChekApi.Series> =
    getPage("api/v1/libraries/$library/series", cursor)

suspend fun ChekClient.publications(series: Long, cursor: String?): ChekApi.Page<ChekApi.PublicationSummary> =
    getPage("api/v1/series/$series/publications", cursor)

suspend fun ChekClient.recentlyAdded(cursor: String?): ChekApi.Page<ChekApi.PublicationSummary> =
    getPage("api/v1/recently-added", cursor)

suspend fun ChekClient.continueReading(): List<ChekApi.ContinueReadingItem> =
    getPage<ChekApi.ContinueReadingItem>("api/v1/me/continue-reading", null, limit = 20).items

suspend fun ChekClient.search(query: String, cursor: String?): ChekApi.Page<ChekApi.PublicationSummary> =
    getPage("api/v1/search", cursor, query = mapOf("q" to query))

suspend fun ChekClient.publication(id: Long): ChekApi.PublicationSummary = get("api/v1/publications/$id")

suspend fun ChekClient.pages(publication: Long): List<ChekApi.PageInfo> =
    get<ChekApi.Items<ChekApi.PageInfo>>("api/v1/publications/$publication/pages").items

/** The saved position, or null when the server has none. */
suspend fun ChekClient.progress(publication: Long): ChekApi.Progress? = try {
    get("api/v1/publications/$publication/progress")
} catch (e: ChekError.NotFound) {
    null
}

@Serializable
data class ProgressUpdate(val expectedRevision: Long, val locator: Locator)

/** Saves a position. Throws [ChekError.ProgressConflict] when another device saved first. */
suspend fun ChekClient.saveProgress(publication: Long, update: ProgressUpdate): ChekApi.Progress =
    put("api/v1/publications/$publication/progress", update)
