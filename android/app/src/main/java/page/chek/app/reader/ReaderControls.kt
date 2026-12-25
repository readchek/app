package page.chek.app.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The reader's colors, so the bars sit in the page rather than on it. */
data class ReaderChrome(val background: Color, val foreground: Color)

/** Close, the title that opens the contents, and appearance. */
@Composable
fun ReaderTopBar(
    title: String,
    subtitle: String?,
    chrome: ReaderChrome,
    isBook: Boolean,
    onClose: () -> Unit,
    onContents: () -> Unit,
    onAppearance: () -> Unit,
) {
    Surface(color = chrome.background, contentColor = chrome.foreground) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Close") }
            Column(
                modifier = Modifier.weight(1f).clickable(onClickLabel = "Contents", onClick = onContents).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.foreground.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onAppearance) {
                Icon(if (isBook) Icons.Outlined.TextFields else Icons.Outlined.Tune, contentDescription = "Appearance")
            }
        }
    }
}

/** The position slider between the previous and next chapter, and comments at the end. */
@Composable
fun ReaderBottomBar(
    location: ReaderLocation?,
    chrome: ReaderChrome,
    neighbors: ReadingNeighbors,
    commentCount: Int?,
    showsComments: Boolean,
    onScrub: (Double) -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onComments: () -> Unit,
    scrubChapter: String? = null,
    onScrubbing: (Double) -> Unit = {},
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    Surface(color = chrome.background, contentColor = chrome.foreground) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(
                label(location, scrub, scrubChapter),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.foreground.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 48.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NeighborButton(neighbors.previous, previous = true, isChapters = neighbors.isChapters, onOpen = onOpen)
                val count = location?.count ?: 1
                val value = scrub ?: when {
                    location == null -> 0f
                    !location.scrubsPages || count <= 1 -> location.progression.toFloat()
                    else -> (location.position - 1).toFloat() / (count - 1)
                }
                Slider(
                    value = value.coerceIn(0f, 1f),
                    onValueChange = {
                        scrub = it
                        onScrubbing(it.toDouble())
                    },
                    onValueChangeFinished = {
                        scrub?.let { onScrub(it.toDouble()) }
                        scrub = null
                    },
                    enabled = location != null,
                    colors = SliderDefaults.colors(inactiveTrackColor = chrome.foreground.copy(alpha = 0.15f)),
                    modifier = Modifier.weight(1f),
                )
                NeighborButton(neighbors.next, previous = false, isChapters = neighbors.isChapters, onOpen = onOpen)
                if (showsComments) {
                    IconButton(onClick = onComments) {
                        BadgedBox(badge = { if ((commentCount ?: 0) > 0) Badge { Text("$commentCount") } }) {
                            Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = commentsLabel(commentCount))
                        }
                    }
                } else {
                    Spacer(Modifier.width(4.dp))
                }
            }
        }
    }
}

@Composable
private fun NeighborButton(item: ReadingItem?, previous: Boolean, isChapters: Boolean, onOpen: (ReadingItem) -> Unit) {
    val description = when {
        previous && isChapters -> "Previous Chapter"
        isChapters -> "Next Chapter"
        previous -> "Previous in Series"
        else -> "Next in Series"
    }
    IconButton(onClick = { item?.let(onOpen) }, enabled = item != null) {
        Icon(if (previous) Icons.Outlined.SkipPrevious else Icons.Outlined.SkipNext, contentDescription = description)
    }
}

fun commentsLabel(count: Int?) = when (count) {
    null, 0 -> "Comments"
    1 -> "1 comment"
    else -> "$count comments"
}

private fun label(location: ReaderLocation?, scrub: Float?, chapter: String?): String {
    location ?: return ""
    if (scrub == null) return location.label
    if (!location.scrubsPages) {
        // Where the slider would land, by the chapter there, before letting go.
        val percent = "${(scrub * 100).roundToInt()}%"
        return if (chapter.isNullOrBlank()) percent else "$chapter · $percent"
    }
    val position = (scrub * (location.count - 1)).roundToInt() + 1
    return "$position of ${location.count}"
}
