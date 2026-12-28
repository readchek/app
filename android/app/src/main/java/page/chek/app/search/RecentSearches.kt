package page.chek.app.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekJson
import java.io.File

/**
 * What you searched for lately, newest first, kept on this device so a
 * search you make often is a tap away.
 */
class RecentSearches(context: Context) {
    private val file = File(context.filesDir, "recent-searches.json")
    private val serializer = ListSerializer(String.serializer())
    private val _items = MutableStateFlow(runCatching { ChekJson.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList()))
    val items: StateFlow<List<String>> = _items.asStateFlow()

    fun add(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        save((listOf(trimmed) + _items.value.filterNot { it.equals(trimmed, ignoreCase = true) }).take(LIMIT))
    }

    fun remove(query: String) = save(_items.value - query)

    fun clear() = save(emptyList())

    private fun save(items: List<String>) {
        _items.value = items
        runCatching { file.writeText(ChekJson.encodeToString(serializer, items)) }
    }

    private companion object {
        const val LIMIT = 10
    }
}

val AppContainer.recentSearches: RecentSearches get() = single { RecentSearches(it.context) }
