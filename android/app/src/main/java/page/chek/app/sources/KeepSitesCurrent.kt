package page.chek.app.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import page.chek.app.data.servers.ServerStore

/**
 * Looks for new versions of sites when the app opens, when it comes back to
 * the screen, and when a library is signed in to. [SiteUpdates] keeps that
 * to a few times a day for each library.
 */
@Composable
fun KeepSitesCurrent(updates: SiteUpdates, servers: ServerStore) {
    val accounts by servers.accounts.collectAsStateWithLifecycle()
    val signedIn = accounts.filter { it.hasSession }.map { it.id }.toSet()
    LifecycleResumeEffect(updates, signedIn) {
        updates.startCheckingAll()
        onPauseOrDispose { }
    }
}
