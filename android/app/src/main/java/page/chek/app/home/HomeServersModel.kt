package page.chek.app.home

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.continueReading
import page.chek.app.data.api.recentlyAdded
import page.chek.app.data.servers.withSession
import java.time.Instant
import kotlinx.serialization.Serializable
import page.chek.app.shared.Snapshot
import page.chek.app.shared.serverProgress

/** A publication someone is reading on a server, maybe on another device. */
@Serializable
data class Elsewhere(val accountId: String, val item: ChekApi.ContinueReadingItem, val date: Long)

/** What's new on one server. */
@Serializable
data class ServerShelf(val accountId: String, val serverName: String, val publications: List<ChekApi.PublicationSummary>)

data class HomeServers(
    val elsewhere: List<Elsewhere> = emptyList(),
    val shelves: List<ServerShelf> = emptyList(),
    /** Whether every server has answered once, so an empty Home is known to be empty. */
    val phase: Phase = Phase.Loading,
) {
    enum class Phase { Loading, Refreshing, Loaded }
}

/**
 * Owns what Home shows from servers. Kept for the app's lifetime, so
 * switching tabs shows the last answer at once instead of empty shelves.
 */
class HomeServersModel(private val app: AppContainer) {
    private val _state = MutableStateFlow(HomeServers())
    val state: StateFlow<HomeServers> = _state.asStateFlow()
    private val snapshot = Snapshot(app.context, "home-servers.json", Saved.serializer())
    private var restored = false

    /** What Home last showed from servers, kept between launches. */
    @Serializable
    private data class Saved(val elsewhere: List<Elsewhere>, val shelves: List<ServerShelf>)

    suspend fun load(refreshing: Boolean = false) {
        // The last answer shows at once on launch, and stands in offline.
        if (!restored) {
            restored = true
            snapshot.read()?.let { saved ->
                val ids = app.servers.accounts.value.map { it.id }.toSet()
                _state.value = HomeServers(
                    saved.elsewhere.filter { it.accountId in ids },
                    saved.shelves.filter { it.accountId in ids },
                    HomeServers.Phase.Refreshing,
                )
            }
        }
        if (refreshing) _state.value = _state.value.copy(phase = HomeServers.Phase.Refreshing)
        val servers = app.servers
        val signedIn = servers.accounts.value.filter { servers.isSignedIn(it.id) }
        val before = _state.value
        val elsewhere = mutableListOf<Elsewhere>()
        val shelves = mutableListOf<ServerShelf>()
        for (account in signedIn) {
            val id = account.id
            var reached = false
            // The shared demo account's places aren't yours.
            if (!account.isDemo) {
                runCatching { servers.withSession(id) { it.continueReading() } }.onSuccess { items ->
                    reached = true
                    app.serverProgress.note(id, items)
                    items.forEach { item ->
                        val date = item.progress.updatedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
                        elsewhere += Elsewhere(id, item, date)
                    }
                }
            }
            val recent = runCatching { servers.withSession(id) { it.recentlyAdded(null) } }.getOrNull()
            if (recent != null) {
                reached = true
                if (recent.items.isNotEmpty()) shelves += ServerShelf(id, account.name, recent.items.take(20))
            }
            // A server that didn't answer keeps what it showed before.
            if (!reached) {
                elsewhere += before.elsewhere.filter { it.accountId == id }
                shelves += before.shelves.filter { it.accountId == id }
            }
        }
        _state.value = HomeServers(elsewhere, shelves, HomeServers.Phase.Loaded)
        snapshot.write(Saved(elsewhere, shelves))
    }
}

val AppContainer.homeServers: HomeServersModel get() = single { HomeServersModel(it) }
