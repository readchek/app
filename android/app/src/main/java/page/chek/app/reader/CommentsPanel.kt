@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.Comment
import page.chek.app.data.api.CommentOrder
import page.chek.app.data.api.CommentRun
import page.chek.app.data.api.sourceImageUrl
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadingState

private val CommentOrder.title: String
    get() = when (this) {
        CommentOrder.Top -> "Top"
        CommentOrder.Newest -> "Newest"
        CommentOrder.Oldest -> "Oldest"
    }

/**
 * Readers' comments on a chapter, from its site and read-only: in the
 * site's orders, with replies on request, spoilers covered until tapped,
 * and a menu on each to hide its author or report it on the site.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(comments: ChapterComments, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(comments) { comments.loadIfNeeded() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.fillMaxWidth().height(620.dp)) {
            Header(comments, onChoose = { scope.launch { comments.choose(it) } })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val phase = comments.phase) {
                    ChapterComments.Phase.Idle, ChapterComments.Phase.Loading -> LoadingState()
                    is ChapterComments.Phase.Failed -> ErrorState(phase.error, onRetry = { scope.launch { comments.load() } })
                    else -> if (comments.items.isEmpty()) {
                        EmptyState(
                            title = "No Comments Yet",
                            message = "No comments yet. What people write on ${comments.site.ifEmpty { "the site" }} shows here.",
                            icon = Icons.AutoMirrored.Outlined.Chat,
                        )
                    } else {
                        CommentList(comments)
                    }
                }
            }
            if (comments.phase != ChapterComments.Phase.Loading) {
                comments.thread?.let { ThreadFooter(comments.site, it) }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun Header(comments: ChapterComments, onChoose: (CommentOrder) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Comments", style = MaterialTheme.typography.titleMedium)
            val count = comments.count
            Text(
                if (count != null && comments.site.isNotEmpty()) "$count on ${comments.site}" else comments.chapter.chapterTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (comments.orders.size > 1) {
            var open by remember { mutableStateOf(false) }
            val current = comments.order ?: CommentOrder.Top
            Box {
                TextButton(onClick = { open = true }) {
                    Text(current.title)
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    comments.orders.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(order.title) },
                            // A check marks the order shown, as the chapter list's order menu does.
                            trailingIcon = {
                                if (order == current) Icon(Icons.Outlined.CheckCircle, contentDescription = "Selected")
                            },
                            onClick = { open = false; onChoose(order) },
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun CommentList(comments: ChapterComments) {
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxWidth()) {
        items(comments.items, key = { it.id }) { comment ->
            CommentThread(comment, comments)
            HorizontalDivider(Modifier.padding(start = 66.dp))
            if (comment.id == comments.items.lastOrNull()?.id) {
                LaunchedEffect(comment.id) { comments.loadMore() }
            }
        }
        item(key = "more") {
            when {
                comments.phase == ChapterComments.Phase.LoadingMore -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator(Modifier.size(40.dp))
                }
                comments.moreFailed -> TextButton(onClick = { scope.launch { comments.loadMore() } }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("Couldn't load more. Try Again")
                }
            }
        }
    }
}

/** A top-level comment and, once asked for, its replies. */
@Composable
private fun CommentThread(comment: Comment, comments: ChapterComments) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val hidden by app.hiddenCommenters.all.collectAsState()
    val isHidden = comment.author.name in hidden[comments.chapter.source].orEmpty()
    val replies = comments.replies[comment.id]
    Column(Modifier.padding(vertical = 12.dp)) {
        CommentRow(comment, comments, isHidden) {
            // Hiding someone folds their whole thread into one line, replies included.
            if (comment.replyCount > 0 && !isHidden) {
                TextButton(onClick = {
                    if (replies != null) comments.closeReplies(comment) else scope.launch { comments.loadReplies(comment) }
                }) {
                    Text(if (replies != null) "Hide Replies" else if (comment.replyCount == 1) "1 reply" else "${comment.replyCount} replies")
                    Icon(if (replies != null) Icons.Filled.ArrowDropUp else Icons.Filled.ArrowDropDown, contentDescription = null)
                }
            }
        }
        if (!isHidden && replies != null) {
            Column(Modifier.padding(start = 42.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (replies) {
                    ChapterComments.Replies.Loading -> LoadingIndicator(Modifier.padding(start = 20.dp).size(32.dp))
                    ChapterComments.Replies.Failed -> TextButton(onClick = { scope.launch { comments.loadReplies(comment) } }, modifier = Modifier.padding(start = 12.dp)) {
                        Text("Couldn't load the replies. Try Again")
                    }
                    is ChapterComments.Replies.Loaded -> {
                        replies.items.forEach { reply ->
                            val replyHidden = reply.author.name in hidden[comments.chapter.source].orEmpty()
                            CommentRow(reply, comments, replyHidden) {}
                        }
                        if (replies.next != null) {
                            TextButton(onClick = { scope.launch { comments.loadReplies(comment) } }, modifier = Modifier.padding(start = 12.dp)) {
                                Text("More Replies")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One comment: who wrote it and when, its text, its score and what [extra] adds. */
@Composable
private fun CommentRow(comment: Comment, comments: ChapterComments, isHidden: Boolean, extra: @Composable () -> Unit) {
    val app = LocalApp.current
    val source = comments.chapter.source
    if (isHidden) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Comments from ${comment.author.name} hidden ·",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { app.hiddenCommenters.setHidden(false, comment.author.name, source) }) { Text("Show") }
        }
        return
    }
    val client = remember(comments.chapter.serverId) { app.servers.client(comments.chapter.serverId) }
    // Spoilers tapped open, by their run's place; the whole comment's is -1.
    var revealed by remember(comment.id) { mutableStateOf(emptySet<Int>()) }
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(comment, client)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The name takes all the room the time leaves, so a badge isn't cut while space is free.
                Text(header(comment), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                // The time is kept whole, and the name gives way instead.
                whenText(comment)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
                CommentMenu(comment, comments)
            }
            if (comment.spoiler && -1 !in revealed) {
                // An opaque block, never a blur, so nothing of the text shows through.
                Text(
                    "Spoiler · Tap to Show",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 20.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { revealed = revealed + -1 }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            } else {
                Text(
                    styled(comment.body, revealed, onReveal = { revealed = revealed + it }),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(end = 20.dp),
                )
                if (comment.images.isNotEmpty() && client != null) CommentImages(comment.images, client)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                comment.score?.let {
                    Row(Modifier.clearAndSetSemantics { contentDescription = "Score $it" }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ArrowDropUp, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Text("$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                extra()
            }
        }
    }
}

@Composable
private fun header(comment: Comment): AnnotatedString {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    return buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(comment.author.name) }
        withStyle(SpanStyle(color = secondary)) {
            comment.author.badge?.takeIf { it.isNotEmpty() }?.let { append(" · $it") }
            comment.replyTo?.let { append(" · to $it") }
        }
    }
}

/** When it was written, and that it was edited since. */
private fun whenText(comment: Comment): String? {
    val parts = buildList {
        comment.publishedAt?.let { add(narrowAgo(it)) }
        if (comment.edited) add("Edited")
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/**
 * How long ago, as "5m ago" or "3mo ago", the way iOS writes a comment's age:
 * numeric and narrow at every distance, where the platform's own relative
 * text turns into a date after a week.
 */
private fun narrowAgo(time: java.time.Instant): String {
    val seconds = (System.currentTimeMillis() - time.toEpochMilli()) / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        seconds < 0 -> "now"
        minutes < 1 -> "${seconds}s ago"
        hours < 1 -> "${minutes}m ago"
        days < 1 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        days < 30 -> "${days / 7}w ago"
        days < 365 -> "${days / 30}mo ago"
        else -> "${days / 365}y ago"
    }
}

/** The runs as one styled text. A covered spoiler shows only "Spoiler" until it's tapped. */
@Composable
private fun styled(runs: List<CommentRun>, revealed: Set<Int>, onReveal: (Int) -> Unit): AnnotatedString {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val cover = MaterialTheme.colorScheme.surfaceContainerHighest
    val link = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        runs.forEachIndexed { index, run ->
            if (run.spoiler == true && index !in revealed) {
                // The cover pads itself; the text around it already has its own spaces.
                // Styled through the link itself, so it isn't underlined like a web link.
                val coverStyle = SpanStyle(color = secondary, background = cover, textDecoration = TextDecoration.None)
                withLink(LinkAnnotation.Clickable("spoiler-$index", TextLinkStyles(coverStyle)) { onReveal(index) }) {
                    append("\u00A0Spoiler\u00A0")
                }
                return@forEachIndexed
            }
            val style = SpanStyle(
                fontWeight = if (run.bold == true) FontWeight.Bold else null,
                fontStyle = if (run.italic == true || run.quote == true) FontStyle.Italic else null,
                textDecoration = if (run.strike == true) TextDecoration.LineThrough else null,
                fontFamily = if (run.code == true) FontFamily.Monospace else null,
                color = if (run.quote == true) secondary else androidx.compose.ui.graphics.Color.Unspecified,
            )
            val url = run.link?.let(ChapterComments::safeLink)
            if (url != null) {
                withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link)))) { withStyle(style) { append(run.text) } }
            } else {
                withStyle(style) { append(run.text) }
            }
        }
    }
}

/** Hide its author, or report it on its site, which is where reports go. */
@Composable
private fun CommentMenu(comment: Comment, comments: ChapterComments) {
    val app = LocalApp.current
    val uri = LocalUriHandler.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "More for ${comment.author.name}'s comment", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Hide Comments from ${comment.author.name}") },
                leadingIcon = { Icon(Icons.Outlined.VisibilityOff, null) },
                onClick = {
                    open = false
                    app.hiddenCommenters.setHidden(true, comment.author.name, comments.chapter.source)
                },
            )
            comment.url?.let(ChapterComments::safeLink)?.let { url ->
                DropdownMenuItem(
                    text = { Text("Report on ${comments.site.ifEmpty { "Site" }}") },
                    leadingIcon = { Icon(Icons.Outlined.Flag, null) },
                    onClick = { open = false; runCatching { uri.openUri(url) } },
                )
            }
        }
    }
}

/** The commenter's picture through the server, or their initial when the site has none. */
@Composable
private fun Avatar(comment: Comment, client: ChekClient?) {
    val path = comment.author.avatarUrl
    Box(
        // Decoration: the name is written beside it.
        Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            comment.author.name.take(1).uppercase(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (path != null && client != null) {
            AsyncImage(
                model = authorizedImage(client, path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(32.dp).clip(CircleShape),
            )
        }
    }
}

@Composable
private fun CommentImages(paths: List<String>, client: ChekClient) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        items(paths) { path ->
            AsyncImage(
                model = authorizedImage(client, path),
                contentDescription = "Picture",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
    }
}

@Composable
private fun authorizedImage(client: ChekClient, path: String): ImageRequest {
    val context = LocalContext.current
    return remember(client, path) {
        val url = client.sourceImageUrl(path)
        ImageRequest.Builder(context).data(url.toString()).apply {
            client.token?.takeIf { client.owns(url) }?.let { httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer $it").build()) }
        }.build()
    }
}

/** Where the comments come from, with the thread on the site. */
@Composable
private fun ThreadFooter(site: String, thread: String) {
    val uri = LocalUriHandler.current
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "From ${site.ifEmpty { "the site" }} · Read-only",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { runCatching { uri.openUri(thread) } }) {
            Text("Open Thread")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}
