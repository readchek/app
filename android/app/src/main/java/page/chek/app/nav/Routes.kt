package page.chek.app.nav

import kotlinx.serialization.Serializable

/** Every screen that can be pushed onto a tab's stack. */
object Routes {
    // Tabs.
    @Serializable data object Home
    @Serializable data object Library
    @Serializable data object Shared
    @Serializable data object Search

    // Shared libraries.
    @Serializable data class Server(val accountId: String)
    @Serializable data class ServerLibrary(val accountId: String, val libraryId: Long, val name: String)
    @Serializable data class Series(val accountId: String, val seriesId: Long, val title: String, val count: Int = 0)
    @Serializable data object AddServer
    @Serializable data class SignIn(val accountId: String, val changeUser: Boolean = false)

    // Sites, read through a server's extensions.
    @Serializable data class Source(val accountId: String, val extensionId: String, val name: String)
    @Serializable data class SourceSeries(val accountId: String, val source: String, val seriesId: String, val title: String)
    @Serializable data class Extensions(val accountId: String)
    @Serializable data object Updates

    @Serializable data object Settings
}
