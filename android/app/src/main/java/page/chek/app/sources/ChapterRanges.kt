package page.chek.app.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import page.chek.app.data.api.ChapterOrder

/** Chapters asked for at once, which is also how long each run in Go to Chapters is. */
internal const val CHAPTER_PAGE_SIZE = 100

/**
 * The series in runs of a page, by position in reading order, for jumping
 * straight to one: 1–100, 101–200 and so on. Only when each chapter has
 * one release, since positions count releases and the runs would otherwise
 * be labelled with numbers no chapter has.
 */
internal fun chapterRanges(total: Int?, chapterCount: Int?): List<IntRange> {
    if (total == null || total <= CHAPTER_PAGE_SIZE || chapterCount != total) return emptyList()
    return (1..total step CHAPTER_PAGE_SIZE).map { it..minOf(it + CHAPTER_PAGE_SIZE - 1, total) }
}

/** Where [range] starts in the list's own order, as the chapters API's offset. */
internal fun rangeOffset(range: IntRange, total: Int, order: ChapterOrder): Int =
    maxOf(0, if (order == ChapterOrder.OldestFirst) range.first - 1 else total - range.last)

/** "1–100", with an en dash as iOS writes it. */
internal fun rangeLabel(range: IntRange): String = "${range.first}\u2013${range.last}"

/** The run the first chapter showing belongs to, so the sheet can tick where you are. */
internal fun currentRange(ranges: List<IntRange>, start: Int, total: Int?, order: ChapterOrder): IntRange? {
    total ?: return null
    val position = if (order == ChapterOrder.OldestFirst) start + 1 else total - start
    return ranges.firstOrNull { position in it }
}

/**
 * A sheet of a long series' chapters in runs of a page, so any chapter is
 * two taps away instead of a long scroll. Runs follow the list's order, so
 * newest first lists the latest run first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoToChaptersSheet(model: SourceSeriesModel, listScope: CoroutineScope, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val ranges = model.ranges.let { if (model.order == ChapterOrder.NewestFirst) it.reversed() else it }
    val current = currentRange(model.ranges, model.start, model.total, model.order)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Text(
            "Go to Chapters",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            items(ranges, key = { it.first }) { range ->
                val isCurrent = range == current
                ListItem(
                    headlineContent = { Text("Chapters ${rangeLabel(range)}") },
                    trailingContent = { if (isCurrent) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .semantics { selected = isCurrent }
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            // In the list's scope: this sheet's own ends as it closes, which would cancel the jump midway.
                            listScope.launch { model.jump(range) }
                            scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
                        }
                        .padding(horizontal = 8.dp),
                )
            }
            // Room under the last run, so it doesn't sit on the sheet's edge.
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

/** At the top of the list after a jump: the page before the one shown. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EarlierChaptersRow(model: SourceSeriesModel, scope: CoroutineScope) {
    val loading = model.phase == PagePhase.LoadingMore
    ListItem(
        headlineContent = {
            Text(
                if (model.order == ChapterOrder.NewestFirst) "Show Newer Chapters" else "Show Earlier Chapters",
                color = MaterialTheme.colorScheme.primary,
            )
        },
        leadingContent = {
            if (loading) LoadingIndicator(Modifier.size(24.dp))
            else Icon(Icons.Outlined.ArrowUpward, null, tint = MaterialTheme.colorScheme.primary)
        },
        modifier = Modifier.clickable(enabled = !loading, role = Role.Button) { scope.launch { model.loadEarlier() } },
    )
}
