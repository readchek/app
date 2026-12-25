package page.chek.app.search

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
enum class KindFilter(val label: String) {
    All("Books and Comics"), Books("Books"), Comics("Comics");

    fun matches(kind: PublicationKind) = when (this) {
        All -> true
        Books -> kind != PublicationKind.Comic
        Comics -> kind == PublicationKind.Comic
    }
}

/** One shared library's answer to a search. */
data class ServerResults(
    val accountId: String,
    val name: String,
    val state: LoadState<List<ChekApi.PublicationSummary>>,
)

/**
 * Searches every signed-in shared library at once, each answering on its
 * own, so a slow one never holds up the rest.
 */
class SearchModel(private val app: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(KindFilter.All)
    /** In the order the libraries are listed, filled in as each answers. */
    var results by mutableStateOf<List<ServerResults>>(emptyList())
        private set

    private var job: Job? = null

    fun update(text: String) {
        if (text == query) return
        query = text
        job?.cancel()
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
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
