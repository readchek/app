package page.chek.app.shared

import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.progress
import page.chek.app.nav.AppRouter
import page.chek.app.reader.PublicationRef
import page.chek.app.reader.ReadingContent
import page.chek.app.reader.ReadingItem
import page.chek.app.reader.progress

/**
 * Opens a server publication where you last were on any device: the
 * server's position when it answers, this device's otherwise. A kept
 * download opens from its file but keeps the server ref, so its place
 * still goes up to the server.
 */
suspend fun AppContainer.openServerPublication(router: AppRouter, accountId: String, pub: ChekApi.PublicationSummary) {
    val ref = PublicationRef.Server(accountId, pub.id)
    val remote = runCatching { servers.client(accountId)?.progress(pub.id) }.getOrNull()
    val kept = downloads.file(accountId, pub.id)
    router.open(
        ReadingItem(
            ref = ref,
            title = pub.title,
            kind = pub.kind,
            content = if (kept != null) ReadingContent.LocalFile(kept, pub.format.lowercase())
            else ReadingContent.ServerPublication(accountId, pub.id, pub.format, pub.pageCount),
            startLocator = remote?.locator ?: progress.position(ref.storageKey)?.locator,
            series = pub.series.title,
            seriesKey = "server/$accountId/series/${pub.series.id}",
        ),
    )
}
