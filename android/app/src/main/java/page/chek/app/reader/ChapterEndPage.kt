@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** What's past the last page: the next chapter or book, if there is one. */
data class ChapterEnd(val next: ReadingItem?, val isChapters: Boolean) {
    val label: String get() = when {
        next == null && isChapters -> "You're caught up"
        next == null -> "That's the last one"
        isChapters -> "Next Chapter"
        else -> "Next in Series"
    }

    val book: BookEnd get() = BookEnd(label, next?.title)
}

/** The chapter's comments, offered again on its end page. */
data class ChapterEndComments(val count: Int?, val open: () -> Unit)

/** A quiet page after the last one; reading on opens what's next. */
@Composable
fun ChapterEndPage(
    end: ChapterEnd,
    color: Color,
    onOpenNext: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    comments: ChapterEndComments? = null,
) {
    // As on iOS: plain type on the page's own color, set to the leading
    // edge and a little above the middle, where the eye takes the middle to be.
    Box(
        modifier = if (fill) modifier.fillMaxSize() else modifier.fillMaxWidth().height(320.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = if (fill) 80.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(end.label, style = MaterialTheme.typography.bodyMedium, color = color.copy(alpha = 0.6f))
            end.next?.let { next ->
                Text(
                    next.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = onOpenNext,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = color.copy(alpha = 0.1f), contentColor = color),
                ) {
                    Text("Read On")
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                }
            }
            // The end of a chapter is where readers look for what others said.
            // As on iOS, only when there's something to read.
            comments?.takeIf { (it.count ?: 0) > 0 }?.let {
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = it.open,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = color.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(commentsLabel(it.count))
                }
            }
        }
    }
}
