package page.chek.app.nav

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import page.chek.app.reader.ReadingItem

enum class AppTab { Home, Library, Shared, Search }

/**
 * Owns where the app is: the tab, each tab's stack (through the nav
 * controller) and the open publication, which covers everything.
 */
@Stable
class AppRouter(val nav: NavHostController) {
    var reading by mutableStateOf<ReadingItem?>(null)
        private set

    /** Set to ask the library to show the system file picker. */
    var isImportingFiles by mutableStateOf(false)

    /** A failure to open something, shown as a dialog over any screen. */
    var openingFailure by mutableStateOf<Pair<String, String?>?>(null)

    fun open(item: ReadingItem) {
        reading = item
    }

    fun closeReader() {
        reading = null
    }

    /** Swaps the open publication, e.g. for the next chapter. */
    fun replaceReading(item: ReadingItem) {
        reading = item
    }

    fun push(route: Any) {
        nav.navigate(route)
    }

    fun back() {
        nav.popBackStack()
    }

    fun select(tab: AppTab) {
        val route: Any = when (tab) {
            AppTab.Home -> Routes.Home
            AppTab.Library -> Routes.Library
            AppTab.Shared -> Routes.Shared
            AppTab.Search -> Routes.Search
        }
        nav.navigate(route) {
            popUpTo(nav.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}

val LocalRouter = compositionLocalOf<AppRouter> { error("No AppRouter") }
