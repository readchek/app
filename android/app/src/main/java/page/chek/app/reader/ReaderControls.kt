@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package page.chek.app.reader

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val iconColors = IconButtonDefaults.iconButtonColors(contentColor = chrome.foreground)
    CenterAlignedTopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes(), colors = iconColors) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        },
        title = {
            Column(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = "Contents", onClick = onContents)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = chrome.foreground.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onAppearance, shapes = IconButtonDefaults.shapes(), colors = iconColors) {
                Icon(if (isBook) Icons.Outlined.TextFields else Icons.Outlined.Tune, contentDescription = "Appearance")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = chrome.background,
            titleContentColor = chrome.foreground,
            navigationIconContentColor = chrome.foreground,
            actionIconContentColor = chrome.foreground,
        ),
    )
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
    inSeries: Boolean = true,
    /** Whether pages turn right to left, as in manga. */
    rightToLeft: Boolean = false,
    navigator: () -> ReaderNavigator? = { null },
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    // One page has nowhere to slide to.
    val hasSlider = location == null || !location.scrubsPages || location.count > 1
    Surface(color = chrome.background, contentColor = chrome.foreground, modifier = Modifier.fillMaxWidth()) {
        Column(
            // As wide as the screen allows, and no wider than reads well on a tablet.
            Modifier.wrapContentWidth().widthIn(max = 600.dp).fillMaxWidth()
                .navigationBarsPadding().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        ) {
            Text(
                label(location, scrub, scrubChapter),
                style = MaterialTheme.typography.labelMedium,
                color = chrome.foreground.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 48.dp)
                    // Says where a turn landed. While the slider moves, it speaks for itself.
                    .semantics { if (scrub == null) liveRegion = LiveRegionMode.Polite },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                // A manga's slider runs the way its pages turn, as its chapter buttons do, so
                // dragging toward the next page moves toward the next chapter too.
                val ambient = LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else ambient) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        // Outside a series there's nothing either side, and two
                        // buttons that never work read as broken.
                        if (inSeries) {
                            NeighborButton(neighbors.previous, previous = true, isChapters = neighbors.isChapters, mirrored = rightToLeft, onOpen = onOpen)
                        } else {
                            Spacer(Modifier.width(12.dp))
                        }
                        val count = location?.count ?: 1
                        val value = scrub ?: when {
                            location == null -> 0f
                            !location.scrubsPages || count <= 1 -> location.progression.toFloat()
                            else -> (location.position - 1).toFloat() / (count - 1)
                        }
                        if (hasSlider) {
                            ReaderSlider(
                                value = value.coerceIn(0f, 1f),
                                spoken = label(location, scrub, scrubChapter),
                                // Page by page, a tick under the finger for each page passed.
                                pages = if (location?.scrubsPages == true) count else null,
                                firstPage = location?.let { it.firstPosition - 1 },
                                chrome = chrome,
                                enabled = location != null,
                                navigator = navigator,
                                onValueChange = {
                                    scrub = it
                                    onScrubbing(it.toDouble())
                                },
                                onValueChangeFinished = {
                                    scrub?.let { onScrub(it.toDouble()) }
                                    scrub = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (inSeries) {
                            NeighborButton(neighbors.next, previous = false, isChapters = neighbors.isChapters, mirrored = rightToLeft, onOpen = onOpen)
                        }
                    }
                }
                if (showsComments) {
                    CommentsButton(commentCount, chrome, onComments)
                } else {
                    Spacer(Modifier.width(if (inSeries) 4.dp else 12.dp))
                }
            }
        }
    }
}

/**
 * The comments bubble with its count, always in the bar while it shows,
 * so what others said is one tap away. A quiet tonal pill in the page's
 * own colors rather than a badge.
 */
@Composable
private fun CommentsButton(count: Int?, chrome: ReaderChrome, onClick: () -> Unit) {
    val hasCount = (count ?: 0) > 0
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = chrome.foreground.copy(alpha = 0.08f),
            contentColor = chrome.foreground,
        ),
        contentPadding = if (hasCount) PaddingValues(start = 12.dp, end = 14.dp) else PaddingValues(horizontal = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).semantics(mergeDescendants = true) { contentDescription = commentsLabel(count) },
    ) {
        Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(20.dp))
        if (hasCount) {
            Spacer(Modifier.width(6.dp))
            Text(compactCount(count ?: 0), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

private fun compactCount(count: Int): String = when {
    count < 1000 -> "$count"
    count < 10_000 -> "%.1fk".format(count / 1000.0).replace(".0k", "k")
    else -> "${count / 1000}k"
}

@Composable
private fun NeighborButton(item: ReadingItem?, previous: Boolean, isChapters: Boolean, mirrored: Boolean, onOpen: (ReadingItem) -> Unit) {
    val description = when {
        previous && isChapters -> "Previous Chapter"
        isChapters -> "Next Chapter"
        previous -> "Previous in Series"
        else -> "Next in Series"
    }
    IconButton(
        onClick = { item?.let(onOpen) },
        enabled = item != null,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = LocalContentColor.current,
            disabledContentColor = LocalContentColor.current.copy(alpha = 0.3f),
        ),
    ) {
        // Skip icons aren't auto-mirrored, so in a right-to-left row they're turned by hand.
        Icon(
            if (previous) Icons.Outlined.SkipPrevious else Icons.Outlined.SkipNext,
            contentDescription = description,
            modifier = if (mirrored) Modifier.graphicsLayer { scaleX = -1f } else Modifier,
        )
    }
}

/**
 * Material 3 Expressive's slider, slimmed for the reader: a thin track, the
 * handle thumb with its gap, and no stop dot at the end, which read as a
 * stray mark beside the page count. The slider keeps a 48dp touch height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSlider(
    value: Float,
    /** Where it is in words, such as "4 of 20". */
    spoken: String,
    pages: Int?,
    /** The first page showing, from 0, when a spread shows more than the one at [value]. */
    firstPage: Int? = null,
    chrome: ReaderChrome,
    enabled: Boolean,
    navigator: () -> ReaderNavigator?,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val colors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = chrome.foreground.copy(alpha = 0.16f),
        disabledInactiveTrackColor = chrome.foreground.copy(alpha = 0.08f),
    )
    var lastPage by remember { mutableIntStateOf(-1) }
    val state = remember { SliderState(value) }
    // The bar owns the value: the slider only reports drags, and shows what it's given.
    if (state.value != value) state.value = value
    val change: (Float) -> Unit = {
        if (pages != null && pages > 1) {
            val page = (it * (pages - 1)).roundToInt()
            if (lastPage >= 0 && page != lastPage) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            lastPage = page
        }
        onValueChange(it)
    }
    // A page at a time for TalkBack and the arrow keys, whose own steps are
    // a twentieth and a hundredth of the slider.
    val steps = enabled && pages != null && pages > 1
    val page = if (steps) (value * (pages!! - 1)).roundToInt() else 0
    fun step(target: Float): Boolean {
        val first = firstPage ?: page
        val next = steppedPage(page, target, pages ?: 1, first)
        // Nowhere further on, or from "Finished", which is past the last page.
        if (next in first..page || (target > page && next <= page)) return false
        onValueChange(next.toFloat() / (pages!! - 1))
        onValueChangeFinished()
        return true
    }
    val towardEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    Slider(
        state,
        onValueChange = change,
        onValueChangeFinished = {
            lastPage = -1
            onValueChangeFinished()
        },
        enabled = enabled,
        colors = colors,
        interactionSource = interaction,
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interaction,
                colors = colors,
                enabled = enabled,
                thumbSize = DpSize(4.dp, 24.dp),
            )
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                colors = colors,
                enabled = enabled,
                drawStopIndicator = null,
                thumbTrackGapSize = 4.dp,
                trackInsideCornerSize = 2.dp,
                modifier = Modifier.height(6.dp),
            )
        },
        modifier = modifier.onPreviewKeyEvent { event ->
            val offset = when (event.key) {
                Key.DirectionUp, towardEnd -> 1
                Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> -1
                else -> 0
            }
            if (!steps || offset == 0) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) step((page + offset).toFloat())
            true
        }.semantics {
            contentDescription = "Position"
            stateDescription = spoken
            // A book's page is a web view, which can't offer these itself.
            pageTurns(navigator)
            if (steps) {
                progressBarRangeInfo = ProgressBarRangeInfo(page.toFloat(), 0f..(pages!! - 1).toFloat(), steps = pages - 2)
                setProgress { target -> step(target) }
            }
        },
    )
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
