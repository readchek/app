package page.chek.app.sources

import android.content.Context
import page.chek.app.AppContainer
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.PublicationKind
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.servers.withSession

/**
 * What each installed site's chapters come in, as the server last said,
 * so a chapter from a site of comics opens at once without first asking
 * whether it's a book.
 */
class SourceFormats(context: Context) {
    private val prefs = context.getSharedPreferences("sources.formats", Context.MODE_PRIVATE)

    fun formats(source: String, server: String): Set<String>? = prefs.getStringSet("$server/$source", null)

    /** Whether every chapter the site serves is pages. False when unknown. */
    fun readsOnlyPages(source: String, server: String): Boolean = formats(source, server) == setOf("images")

    /**
     * Whether the site's chapters can be kept for reading offline, which is
     * done page by page. Books are kept once opened instead. True when unknown.
     */
    fun canDownload(source: String, server: String): Boolean = formats(source, server)?.contains("images") ?: true

    /** How a chapter from the site opens: as a comic unless it may be a file. */
    fun kind(source: String, server: String): PublicationKind {
        val formats = formats(source, server) ?: return PublicationKind.Comic
        return if ("images" in formats || formats.isEmpty()) PublicationKind.Comic
        else if ("pdf" in formats && "epub" !in formats) PublicationKind.Pdf
        else PublicationKind.Book
    }

    /** Remembers the formats of everything installed on [server]. */
    fun remember(installed: List<InstalledExtension>, server: String) {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$server/") }.forEach { editor.remove(it) }
        installed.forEach { editor.putStringSet("$server/${it.id}", (it.formats ?: listOf("images")).toSet()) }
        editor.apply()
    }
}

val AppContainer.sourceFormats: SourceFormats get() = single { SourceFormats(it.context) }

/**
 * Learns what [source]'s chapters come in when nothing is known yet, as
 * when a series is opened before Sites ever was, so a book site's
 * chapters don't open as comics.
 */
suspend fun AppContainer.learnFormats(account: String, source: String) {
    if (sourceFormats.formats(source, account) != null) return
    runCatching { servers.withSession(account) { it.installedExtensions() } }
        .getOrNull()?.let { sourceFormats.remember(it, account) }
}
