package page.chek.app.ui.components

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import page.chek.app.data.api.ChekError

/** A screen that isn't built yet. */
@Composable
fun Placeholder(title: String) = EmptyState(title = title, message = null)

/**
 * The quiet empty or error state every screen uses: an icon, a title, a
 * line of help and at most one action. Never a card.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyState(
    title: String,
    message: String?,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) ShapedIcon(icon, Modifier.padding(bottom = 8.dp))
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (message != null) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                // On a tablet one long line is hard to read; keep it to a phone's measure.
                modifier = Modifier.widthIn(max = 400.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            FilledTonalButton(onClick = onAction, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 8.dp)) { Text(actionLabel) }
        }
    }
}

/**
 * An icon set in one of Material 3 Expressive's soft shapes, tinted with
 * the brand's primary container: how Pixel apps head an empty screen.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapedIcon(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 96.dp) {
    Box(
        modifier
            .size(size)
            .background(MaterialTheme.colorScheme.primaryContainer, MaterialShapes.Cookie9Sided.toShape()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.42f), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** Material 3 Expressive's shape-morphing loading indicator, centered. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        LoadingIndicator()
    }
}

@Composable
fun ErrorState(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val chek = error as? ChekError
    EmptyState(
        title = chek?.title ?: "Couldn't Load Content",
        message = chek?.recovery ?: error.message,
        icon = Icons.Outlined.CloudOff,
        actionLabel = if (onRetry != null) "Try Again" else null,
        onAction = onRetry,
        modifier = modifier,
    )
}

/** What a screen's data is doing. Screens keep one of these, never flags. */
sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Loaded<T>(val value: T) : LoadState<T>
    data class Failed(val error: Throwable) : LoadState<Nothing>
}
