package page.chek.app.data.api

// Calls only the Shared screens make.

/** Searches one library, so a big one can be searched without the others answering. */
suspend fun ChekClient.search(query: String, library: Long, cursor: String?): ChekApi.Page<ChekApi.PublicationSummary> =
    getPage("api/v1/search", cursor, query = mapOf("q" to query, "libraryId" to library.toString()))
