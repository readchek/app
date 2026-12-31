package page.chek.app.ui.components

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.Icon
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import page.chek.app.data.api.ChekClient

/** Covers are 2:3, like a paperback, rounded like the theme's small shape so every shelf and grid matches. */
const val CoverAspect = 2f / 3f
val CoverShape = RoundedCornerShape(10.dp)

/**
 * A cover from a URL, a file or anything Coil loads, with the title drawn
 * on a mist background while it loads or when there's none.
 */
@Composable
fun Cover(
    model: Any?,
    title: String,
    modifier: Modifier = Modifier,
    client: ChekClient? = null,
) {
    val context = LocalContext.current
    val request = when {
        model == null -> null
        // Only the account's own server gets its token; a site's cover URL never does.
        client?.token != null && (model is String || model is okhttp3.HttpUrl) && client.owns(model.toString()) -> ImageRequest.Builder(context)
            .data(model.toString())
            .httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer ${client.token}").build())
            .build()
        else -> model
    }
    Box(
        modifier
            .aspectRatio(CoverAspect)
            .clip(CoverShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            // The title is always written beside a cover, so one that draws it too would say it twice.
            .clearAndSetSemantics {},
    ) {
        if (request != null) {
            SubcomposeAsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { CoverTitle(title) },
                error = { CoverTitle(title) },
            )
        } else {
            CoverTitle(title)
        }
    }
}

@Composable
private fun CoverTitle(title: String) = BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    // A list row's thumbnail is too narrow for words, which broke a letter per line; a book mark reads better there.
    if (maxWidth < 72.dp) {
        Icon(
            Icons.AutoMirrored.Outlined.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(minOf(maxWidth * 0.5f, 24.dp)),
        )
        return@BoxWithConstraints
    }
    Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 4,
        )
    }
}
