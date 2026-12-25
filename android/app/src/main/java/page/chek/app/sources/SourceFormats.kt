package page.chek.app.sources

import android.content.Context
import page.chek.app.AppContainer
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.PublicationKind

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
