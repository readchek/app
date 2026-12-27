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
import androidx.compose.material3.Button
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
    Column(
        modifier = (if (fill) modifier.fillMaxSize() else modifier.fillMaxWidth().height(320.dp)).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(end.label, style = MaterialTheme.typography.bodyMedium, color = color.copy(alpha = 0.6f))
        end.next?.let { next ->
            Text(next.title, style = MaterialTheme.typography.titleLarge, color = color, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onOpenNext, shapes = ButtonDefaults.shapes()) { Text("Read On") }
        }
        // The end of a chapter is where readers look for what others said.
        // As on iOS, only when there's something to read.
        comments?.takeIf { (it.count ?: 0) > 0 }?.let {
            TextButton(onClick = it.open, shapes = ButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(commentsLabel(it.count))
            }
        }
    }
}
