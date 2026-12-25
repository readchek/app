package page.chek.app.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import page.chek.app.data.api.ChekApi

/** Where a paged listing is. */
sealed interface PagedPhase {
    data object Idle : PagedPhase
    data object Loading : PagedPhase
    /** Some pages are in and there are more. */
    data object Loaded : PagedPhase
    data object LoadingMore : PagedPhase
    /** Every page is in. */
    data object Complete : PagedPhase
    data class Failed(val error: Throwable) : PagedPhase
}

/**
 * A server listing loaded a page at a time as you scroll. One request
 * runs at a time, and a reload drops answers to requests made before it,
 * so a slow page never lands in a fresh list. A ViewModel, so the list
 * and its place survive going into a series and back.
 */
class PagedList<T>(
    private val id: (T) -> Any,
    private val fetch: suspend (cursor: String?) -> ChekApi.Page<T>,
) : ViewModel() {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var phase by mutableStateOf<PagedPhase>(PagedPhase.Idle)
        private set
    /** Why the last reload failed while the items from before still show. */
    var staleError by mutableStateOf<Throwable?>(null)
        private set

    private var cursor: String? = null
    private var generation = 0
    private var job: Job? = null

    fun loadIfNeeded() {
        if (phase == PagedPhase.Idle) reload()
    }

    fun reload() {
        generation += 1
        val current = generation
        job?.cancel()
        if (items.isEmpty()) phase = PagedPhase.Loading
        job = viewModelScope.launch {
            try {
                val page = fetch(null)
                if (current != generation) return@launch
                items = page.items
                cursor = page.nextCursor
                phase = if (page.nextCursor == null) PagedPhase.Complete else PagedPhase.Loaded
                staleError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (current != generation) return@launch
                if (items.isEmpty()) {
                    phase = PagedPhase.Failed(e)
                } else {
                    phase = if (cursor == null) PagedPhase.Complete else PagedPhase.Loaded
                    staleError = e
                }
            }
        }
    }

    /** Loads the next page when the item at [index] is close to the end. */
    fun loadMore(index: Int) {
        if (phase != PagedPhase.Loaded || index < items.size - 10) return
        val current = generation
        phase = PagedPhase.LoadingMore
        job = viewModelScope.launch {
            try {
                val page = fetch(cursor)
                if (current != generation) return@launch
                // Pages can overlap when items are added while you scroll.
                val known = items.map(id).toHashSet()
                items = items + page.items.filterNot { id(it) in known }
                cursor = page.nextCursor
                phase = if (page.nextCursor == null) PagedPhase.Complete else PagedPhase.Loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Scrolling to the end again retries.
                if (current == generation) phase = PagedPhase.Loaded
            }
        }
    }
}
