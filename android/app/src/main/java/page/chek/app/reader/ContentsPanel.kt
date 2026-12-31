package page.chek.app.reader

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import page.chek.app.LocalApp

/** The table of contents for a book, or every page for a comic. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    session: ReaderSession,
    content: OpenedContent,
    chapters: List<ReadingItem>,
    onOpenChapter: (ReadingItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var showsChapters by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Contents",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        session.rights?.let { RightsSection(it) }
        if (chapters.isNotEmpty()) {
            ConnectedChoices(
                options = listOf(false, true),
                selected = showsChapters,
                label = { if (it) "Chapters" else "This Chapter" },
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            ) { showsChapters = it }
        }
        if (showsChapters) {
            ChaptersList(session, chapters, onOpenChapter)
        } else when (content) {
            is OpenedContent.Book -> BookContents(session, onDismiss)
            is OpenedContent.Comic -> PageGrid(session, content.pages.size, content.pages, onDismiss)
            is OpenedContent.Pdf -> PageGrid(session, session.location?.count ?: 0, null, onDismiss)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** A site series' chapters, with the open one marked. */
@Composable
private fun ChaptersList(session: ReaderSession, chapters: List<ReadingItem>, onOpen: (ReadingItem) -> Unit) {
    val app = LocalApp.current
    val current = session.item.ref.storageKey
    val positions by app.progress.positions.collectAsState()
    val start = remember(chapters) { chapters.indexOfFirst { it.ref.storageKey == current }.coerceAtLeast(0) }
    LazyColumn(
        state = rememberLazyListState(initialFirstVisibleItemIndex = start),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.height(520.dp),
    ) {
        itemsIndexed(chapters, key = { _, it -> it.ref.storageKey }) { _, chapter ->
            val isCurrent = chapter.ref.storageKey == current
            val status = ReadingStatus.of(positions[chapter.ref.storageKey])
            ListItem(
                headlineContent = {
                    Text(
                        chapter.title,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                        color = when {
                            isCurrent -> MaterialTheme.colorScheme.primary
                            status == ReadingStatus.Finished -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> Color.Unspecified
                        },
                    )
                },
                colors = currentColors(isCurrent),
                modifier = Modifier.currentRow().semantics { selected = isCurrent }.clickable(enabled = !isCurrent) { onOpen(chapter) },
            )
        }
    }
}

@Composable
private fun BookContents(session: ReaderSession, onDismiss: () -> Unit) {
    val entries = session.toc
    if (entries.isEmpty()) {
        Text(
            "This book doesn't have a table of contents.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
        return
    }
    val current = session.location?.chapter
    // Opens on the chapter you're in, as on iOS, not at the top of a long list.
    val start = remember(entries) { entries.indexOfFirst { it.title == current }.coerceAtLeast(0) }
    LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 16.dp)) {
        itemsIndexed(entries) { _, entry ->
            val isCurrent = entry.title == current
            ListItem(
                headlineContent = {
                    Text(
                        entry.title,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                },
                colors = currentColors(isCurrent),
                modifier = Modifier
                    .padding(start = (entry.depth * 16).dp)
                    .currentRow()
                    .semantics { selected = isCurrent }
                    .clickable {
                        session.navigator?.goToHref(entry.href)
                        onDismiss()
                    },
            )
        }
    }
}

@Composable
private fun PageGrid(session: ReaderSession, count: Int, pages: List<Any>?, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val current = (session.location?.position ?: 1) - 1
    // Opens on the page you're on, not the first, in a long book.
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = (current - 4).coerceAtLeast(0))
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(88.dp),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 16.dp),
        modifier = Modifier.fillMaxWidth().height(520.dp),
    ) {
        itemsIndexed(List(count) { it }) { index, _ ->
            val shape = MaterialTheme.shapes.small
            val isCurrent = index == current
            // The number goes under the page rather than on it, so nothing
            // sits over the art, and it reads on a white page too.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .semantics(mergeDescendants = true) {
                        selected = isCurrent
                        contentDescription = "Page ${index + 1}"
                    }
                    .clickable(onClickLabel = "Go to page ${index + 1}") {
                        session.navigator?.goToPage(index)
                        onDismiss()
                    }
                    .padding(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .aspectRatio(2f / 3f)
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .then(if (isCurrent) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
                ) {
                    if (pages == null) {
                        // A PDF's pages aren't drawn this small, so its number stands in for it.
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        AsyncImage(
                            model = pages[index],
                            imageLoader = app.readerImages,
                            // The number under it says which.
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
                if (pages != null) Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Rows sit in a pill, and the open one fills it, like a navigation drawer's active item. */
private fun Modifier.currentRow() = padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp))

@Composable
private fun currentColors(isCurrent: Boolean) = ListItemDefaults.colors(
    containerColor = if (isCurrent) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
)
