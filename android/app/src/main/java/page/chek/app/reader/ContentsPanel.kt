package page.chek.app.reader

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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                listOf(false, true).forEachIndexed { index, chaptersTab ->
                    SegmentedButton(
                        selected = showsChapters == chaptersTab,
                        onClick = { showsChapters = chaptersTab },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        label = { Text(if (chaptersTab) "Chapters" else "This Chapter") },
                    )
                }
            }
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
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = !isCurrent) { onOpen(chapter) },
            )
        }
    }
}

@Composable
private fun BookContents(session: ReaderSession, onDismiss: () -> Unit) {
    val entries = session.toc
    if (entries.isEmpty()) {
        Text(
            "This book has no contents.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
        return
    }
    val current = session.location?.chapter
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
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
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier
                    .clickable {
                        session.navigator?.goToHref(entry.href)
                        onDismiss()
                    }
                    .padding(start = (entry.depth * 16).dp),
            )
        }
    }
}

@Composable
private fun PageGrid(session: ReaderSession, count: Int, pages: List<Any>?, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val current = (session.location?.position ?: 1) - 1
    LazyVerticalGrid(
        columns = GridCells.Adaptive(88.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier.fillMaxWidth().height(520.dp),
    ) {
        itemsIndexed(List(count) { it }) { index, _ ->
            val shape = RoundedCornerShape(4.dp)
            Box(
                modifier = Modifier
                    .padding(6.dp)
                    .aspectRatio(2f / 3f)
                    .clip(shape)
                    .then(if (index == current) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                    .clickable {
                        session.navigator?.goToPage(index)
                        onDismiss()
                    },
                contentAlignment = Alignment.BottomCenter,
            ) {
                if (pages != null) {
                    AsyncImage(
                        model = pages[index],
                        imageLoader = app.readerImages,
                        contentDescription = "Page ${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pages != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp).align(if (pages != null) Alignment.BottomCenter else Alignment.Center),
                )
            }
        }
    }
}
