package page.chek.app.shared

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.progress
import page.chek.app.data.servers.ServerStore

/**
 * Where you are in server publications as the server keeps it, so a
 * series read on another device shows its places here too. This device's
 * own positions still win, through [page.chek.app.reader.ReadingStatus.orServer].
 */
class ServerProgressStore(private val servers: ServerStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _fractions = MutableStateFlow<Map<String, Double>>(emptyMap())
    /** Keyed by [DownloadStore.key]; missing means unread or not asked yet. */
    val fractions: StateFlow<Map<String, Double>> = _fractions.asStateFlow()
    private val asked = mutableSetOf<String>()
    // A long series asks a few at a time rather than all at once.
    private val permits = Semaphore(4)

    /** Notes what a continue-reading answer says. */
    fun note(account: String, items: List<ChekApi.ContinueReadingItem>) {
        val found = items.mapNotNull { item ->
            item.progress.locator?.locations?.totalProgression?.let { DownloadStore.key(account, item.publication.id) to it }
        }
        if (found.isNotEmpty()) _fractions.value = _fractions.value + found
    }

    /** Asks the server for each publication's place once while the app runs. */
    fun fetch(account: String, publications: List<Long>) {
        if (account == page.chek.app.data.servers.DemoMode.ACCOUNT_ID) return
        val client = servers.client(account) ?: return
        val wanted = synchronized(asked) { publications.map { DownloadStore.key(account, it) to it }.filter { asked.add(it.first) } }
        for ((key, id) in wanted) {
            scope.launch {
                permits.withPermit {
                    val fraction = runCatching { client.progress(id)?.locator?.locations?.totalProgression }.getOrNull()
                    if (fraction != null) _fractions.value = _fractions.value + (key to fraction)
                }
            }
        }
    }

    /** Forgets an account's places, when someone else signs in or it's removed. */
    fun forget(account: String) {
        synchronized(asked) { asked.removeAll { it.startsWith("$account/") } }
        _fractions.value = _fractions.value.filterKeys { !it.startsWith("$account/") }
    }
}

val AppContainer.serverProgress: ServerProgressStore get() = single { ServerProgressStore(it.servers) }
