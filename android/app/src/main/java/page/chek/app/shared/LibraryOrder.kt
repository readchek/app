package page.chek.app.shared

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.chek.app.AppContainer
import page.chek.app.data.servers.ServerAccount

/**
 * The order you put your shared libraries in, kept apart from the
 * accounts themselves as the iOS app's `sortIndex` is. A library not
 * moved yet keeps its place by when it was added.
 */
class LibraryOrderStore(context: Context) {
    private val prefs = context.getSharedPreferences("library-order", Context.MODE_PRIVATE)
    private val _order = MutableStateFlow(prefs.getString(KEY, null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList())
    val order: StateFlow<List<String>> = _order.asStateFlow()

    fun sorted(accounts: List<ServerAccount>, order: List<String> = _order.value): List<ServerAccount> {
        val byAdded = accounts.sortedBy { it.addedAt }
        val index = order.withIndex().associate { it.value to it.index }
        return byAdded.withIndex()
            .sortedBy { (i, account) -> index[account.id] ?: (order.size + i) }
            .map { it.value }
    }

    /** Moves [account] [by] places, up when negative, within [accounts] as shown. */
    fun move(account: String, by: Int, accounts: List<ServerAccount>) {
        val ids = sorted(accounts).map { it.id }.toMutableList()
        val from = ids.indexOf(account)
        if (from < 0) return
        val to = (from + by).coerceIn(0, ids.lastIndex)
        if (to == from) return
        ids.add(to, ids.removeAt(from))
        _order.value = ids
        prefs.edit { putString(KEY, ids.joinToString("\n")) }
    }

    private companion object {
        const val KEY = "ids"
    }
}

val AppContainer.libraryOrder: LibraryOrderStore get() = single { LibraryOrderStore(it.context) }
