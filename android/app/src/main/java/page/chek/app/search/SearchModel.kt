package page.chek.app.search

import page.chek.app.data.api.searchSource
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.api.SourceSeriesItem
import page.chek.app.data.api.InstalledExtension
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.PublicationKind
import page.chek.app.data.api.search
import page.chek.app.data.servers.withSession
import page.chek.app.ui.components.LoadState

/** Which kinds of publication a search shows. */
enum class KindFilter(val label: String, val shortLabel: String = label) {
    All("Books and Comics", "All"), Books("Books"), Comics("Comics");

    fun matches(kind: PublicationKind) = when (this) {
        All -> true
        Books -> kind != PublicationKind.Comic
        Comics -> kind == PublicationKind.Comic
    }
}

/** Where a search's results show from: everywhere, or only one place. */
sealed interface SearchScope {
    data object Everywhere : SearchScope
    /** The books and comics on this device. */
    data object Library : SearchScope
    data class Server(val accountId: String) : SearchScope
    data class Site(val accountId: String, val sourceId: String) : SearchScope
}

/** One shared library's answer to a search. */
data class ServerResults(
    val accountId: String,
    val name: String,
    val state: LoadState<List<ChekApi.PublicationSummary>>,
)

/** One site's answer to a search, a site added to a shared library. */
data class SiteResults(
    val accountId: String,
    val source: InstalledExtension,
    val state: LoadState<List<SourceSeriesItem>>,
) {
    val id: String get() = "$accountId/${source.id}"

    /** Whether the site's chapters can be of [filter]'s kind, by the formats it reads; older sites read pages. */
    fun matches(filter: KindFilter): Boolean {
        val formats = source.formats ?: listOf("images")
        return when (filter) {
            KindFilter.All -> true
            KindFilter.Comics -> "images" in formats
            KindFilter.Books -> "epub" in formats || "pdf" in formats
        }
    }
}

/**
 * Searches every signed-in shared library at once, each answering on its
 * own, so a slow one never holds up the rest.
 */
class SearchModel(private val app: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(KindFilter.All)
    var scope by mutableStateOf<SearchScope>(SearchScope.Everywhere)
    /** In the order the libraries are listed, filled in as each answers. */
    var results by mutableStateOf<List<ServerResults>>(emptyList())
        private set

    /** Each site added to a signed-in library, filled in as each answers. */
    var sites by mutableStateOf<List<SiteResults>>(emptyList())
        private set

    private var job: Job? = null
    private val installed = mutableMapOf<String, Pair<Long, List<InstalledExtension>>>()

    fun update(text: String) {
        if (text == query) return
        query = text
        job?.cancel()
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
            sites = emptyList()
            return
        }
        job = viewModelScope.launch {
            // Waiting for a pause in typing keeps servers from getting a
            // request per keystroke. A new keystroke cancels the wait.
            delay(300)
            search(trimmed)
        }
    }

    fun retry(accountId: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { searchOne(accountId, trimmed) }
    }

    private suspend fun search(text: String) {
        val accounts = app.servers.accounts.value.filter { app.servers.isSignedIn(it.id) }
        results = accounts.map { ServerResults(it.id, it.name, LoadState.Loading) }
        accounts.forEach { account -> viewModelScope.launch { searchOne(account.id, text) } }
        // A site answers each search with requests to the site itself,
        // which its bot checks count, so it waits for typing to rest longer.
        delay(700)
        val found = accounts.flatMap { account -> sitesOf(account.id).map { SiteResults(account.id, it, LoadState.Loading) } }
        if (query.trim() != text) return
        sites = found
        found.forEach { site -> viewModelScope.launch { searchSite(site.id, text) } }
    }

    fun retrySite(id: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { searchSite(id, trimmed) }
    }

    /** A library's usable sites, asked again after two minutes. */
    private suspend fun sitesOf(accountId: String): List<InstalledExtension> {
        installed[accountId]?.let { (at, list) -> if (System.currentTimeMillis() - at < 120_000) return list }
        val list = runCatching { app.servers.withSession(accountId) { it.installedExtensions() }.filter { it.usable } }.getOrNull()
            ?: return installed[accountId]?.second ?: emptyList()
        installed[accountId] = System.currentTimeMillis() to list
        return list
    }

    private suspend fun searchSite(id: String, text: String) {
        val site = sites.firstOrNull { it.id == id } ?: return
        setSite(id, LoadState.Loading)
        val state = try {
            LoadState.Loaded(app.servers.withSession(site.accountId) { it.searchSource(site.source.id, text, 1).items })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LoadState.Failed(e)
        }
        if (query.trim() == text) setSite(id, state)
    }

    private fun setSite(id: String, state: LoadState<List<SourceSeriesItem>>) {
        sites = sites.map { if (it.id == id) it.copy(state = state) else it }
    }

    private suspend fun searchOne(accountId: String, text: String) {
        set(accountId, LoadState.Loading)
        val state = try {
            LoadState.Loaded(app.servers.withSession(accountId) { it.search(text, null).items })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LoadState.Failed(e)
        }
        // An answer to an older query is dropped.
        if (query.trim() == text) set(accountId, state)
    }

    private fun set(accountId: String, state: LoadState<List<ChekApi.PublicationSummary>>) {
        results = results.map { if (it.accountId == accountId) it.copy(state = state) else it }
    }
}
