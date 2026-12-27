package page.chek.app.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.library.Book
import page.chek.app.library.library
import page.chek.app.nav.LocalRouter
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.progress
import page.chek.app.shared.openServerPublication
import page.chek.app.ui.components.Cover
import page.chek.app.reader.SourceChapterRef
import page.chek.app.sources.readingItem
import page.chek.app.data.api.sourceImageUrl

/** What you read most recently and haven't finished, so it resumes from anywhere in the app. */
private sealed interface NowReading {
    val title: String
    val fraction: Double

    data class Local(val book: Book, override val fraction: Double) : NowReading {
        override val title get() = book.title
    }

    data class Remote(val accountId: String, val publication: ChekApi.PublicationSummary, override val fraction: Double) : NowReading {
        override val title get() = publication.title
    }

    data class Site(val chapter: SourceChapterRef, override val fraction: Double) : NowReading {
        override val title get() = chapter.seriesTitle
    }
}

/**
 * A quiet bar above the navigation bar with what you're reading, as a
 * music app shows what's playing. Shows nothing when there's nothing to
 * resume. Server publications are those Home knows, from the library you
 * are signed in to.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NowReadingBar(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val books by app.library.books.collectAsStateWithLifecycle()
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val home by app.homeServers.state.collectAsStateWithLifecycle()
    val current = remember(books, positions, home) {
        val known = (home.elsewhere.map { it.accountId to it.item.publication } +
            home.shelves.flatMap { shelf -> shelf.publications.map { shelf.accountId to it } })
            .associateBy { (account, pub) -> "server/$account/${pub.id}" }
        val candidates = positions.entries
            .filter { (_, position) -> ReadingStatus.of(position) is ReadingStatus.InProgress }
            .sortedByDescending { it.value.updatedAt }
        candidates.firstNotNullOfOrNull { (key, position) ->
            when {
                key.startsWith("local/") -> books.firstOrNull { it.ref.storageKey == key }?.let { NowReading.Local(it, position.progression) }
                key.startsWith("server/") -> known[key]?.let { (account, pub) ->
                    // Signed out, it would open to an alert.
                    if (app.servers.isSignedIn(account)) NowReading.Remote(account, pub, position.progression) else null
                }
                key.startsWith("source/") -> position.chapter
                    ?.takeIf { app.servers.isSignedIn(it.serverId) }
                    ?.let { NowReading.Site(it, position.progression) }
                else -> null
            }
        }
    } ?: return

    val open = {
        when (current) {
            is NowReading.Local -> router.open(app.library.readingItem(current.book))
            is NowReading.Remote -> scope.launch { app.openServerPublication(router, current.accountId, current.publication) }
            is NowReading.Site -> router.open(app.readingItem(current.chapter))
        }
        Unit
    }
    // A mini player in the Pixel style: a tonal strip on the navigation bar's surface,
    // with how far you are as a thin line along its top instead of a divider.
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            LinearProgressIndicator(
                progress = { current.fraction.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = open)
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (current) {
                    is NowReading.Local -> Cover(current.book.coverFile(app.library.root), current.title, Modifier.width(28.dp))
                    is NowReading.Remote -> {
                        val client = remember(current.accountId) { app.servers.client(current.accountId) }
                        Cover(client?.coverUrl(current.publication.id), current.title, Modifier.width(28.dp), client = client)
                    }
                    is NowReading.Site -> {
                        val client = remember(current.chapter.serverId) { app.servers.client(current.chapter.serverId) }
                        Cover(current.chapter.seriesCoverPath?.let { client?.sourceImageUrl(it) }, current.title, Modifier.width(28.dp), client = client)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(current.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Which chapter, for a site's series; how far shows on the line above.
                    val detail = when {
                        current is NowReading.Site -> current.chapter.chapterTitle
                        current.fraction >= 0.01 -> "${(current.fraction * 100).toInt()}%"
                        else -> null
                    }
                    if (detail != null) {
                        Text(
                            detail,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FilledTonalIconButton(onClick = open, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Continue reading ${current.title}")
                }
            }
        }
    }
}
