package page.chek.app.sources

import androidx.compose.ui.draw.clip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.SourceSeriesItem
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.api.searchSource
import page.chek.app.data.servers.ServerStore
import page.chek.app.data.servers.withSession
import page.chek.app.library.Metrics
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import java.io.File

/** The series a site added to a shared library shows first. */
@Serializable
data class SiteShelf(val account: String, val source: InstalledExtension, val series: List<SourceSeriesItem>) {
    val id: String get() = "$account/${source.id}"
}

@Serializable
private data class StoredShelves(val version: Int = 1, val shelves: List<SiteShelf> = emptyList())

/**
 * Owns Home's site shelves: the first page each site added to a signed-in
 * library lists. What they showed last time appears at once, and a site
 * that's slow or down keeps its last shelf.
 */
class SiteShelfStore(cacheDir: File, private val servers: ServerStore) {
    private val file = File(cacheDir, "home-sites.json")
    private val _shelves = MutableStateFlow<List<SiteShelf>?>(null)
    /** Null until the saved shelves have been read. */
    val shelves: StateFlow<List<SiteShelf>?> = _shelves.asStateFlow()

    suspend fun load() {
        val signedIn = servers.accounts.value.map { it.id }.filter { servers.isSignedIn(it) }
        if (_shelves.value == null) {
            val saved = withContext(Dispatchers.IO) {
                runCatching { ChekJson.decodeFromString<StoredShelves>(file.readText()).shelves }.getOrNull()
            }
            _shelves.value = saved.orEmpty().filter { it.account in signedIn }
        }
        val before = _shelves.value.orEmpty()
        val shelves = mutableListOf<SiteShelf>()
        for (account in signedIn) {
            val installed = runCatching { servers.withSession(account) { it.installedExtensions() } }.getOrNull()
            if (installed == null) {
                // Not reached: what it showed before stays.
                shelves += before.filter { it.account == account }
                continue
            }
            for (source in installed.filter { it.usable }) {
                val page = runCatching { servers.withSession(account) { it.searchSource(source.id, "", 1) } }.getOrNull()
                if (page != null) {
                    if (page.items.isNotEmpty()) shelves += SiteShelf(account, source, page.items.take(20))
                } else {
                    before.firstOrNull { it.account == account && it.source.id == source.id }?.let { shelves += it }
                }
            }
        }
        _shelves.value = shelves
        withContext(Dispatchers.IO) {
            runCatching { page.chek.app.data.StoreFiles.write(file, ChekJson.encodeToString(StoredShelves.serializer(), StoredShelves(shelves = shelves))) }
        }
    }
}

val AppContainer.siteShelves: SiteShelfStore get() = single { SiteShelfStore(it.context.cacheDir, it.servers) }

/**
 * A shelf for every site added to a signed-in library, headed by the
 * site's name and leading to everything it has, so adding a site puts
 * something to read on Home straight away. Shows nothing without sites.
 * Loads when it first appears; call [SiteShelfStore.load] to refresh.
 */
@Composable
fun SiteShelves(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val shelves by app.siteShelves.shelves.collectAsState()
    val accounts by app.servers.accounts.collectAsState()
    LaunchedEffect(accounts.map { it.id }) { app.siteShelves.load() }
    val list = shelves.orEmpty()
    if (list.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Metrics.sectionSpacing)) {
        list.forEach { shelf ->
            val client = remember(shelf.account) { app.servers.client(shelf.account) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { router.push(Routes.Source(shelf.account, shelf.source.id, shelf.source.name)) }
                        .padding(horizontal = Metrics.margin, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(shelf.source.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Metrics.margin),
                    horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
                ) {
                    items(shelf.series, key = { it.id }) { series ->
                        SeriesCell(
                            series,
                            client,
                            Modifier.width(Metrics.shelfCoverWidth).clip(MaterialTheme.shapes.small).clickable {
                                router.push(Routes.SourceSeries(shelf.account, shelf.source.id, series.id, series.title))
                            },
                        )
                    }
                }
            }
        }
    }
}
