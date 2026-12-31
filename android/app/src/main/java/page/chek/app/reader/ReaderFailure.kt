@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.PublicationKind
import page.chek.app.ui.theme.filledButtonColors

/** Why something couldn't be opened, in the iOS app's words. */
sealed class ReaderFailure(val title: String, override val message: String) : Exception(message) {
    data object Unsupported : ReaderFailure("Can't Open This File", "Chek doesn't support this kind of file.")
    data object Damaged : ReaderFailure("Couldn't Open", "The file may be damaged.")
    data object Protected : ReaderFailure("Protected Book", "This book is protected by DRM, which Chek can't open.")
    class Server(error: ChekError) : ReaderFailure(error.title, error.recovery ?: "Try again later.")
    class Other(reason: String?) : ReaderFailure("Couldn't Open", reason ?: "The file may be damaged.")

    companion object {
        fun of(error: Throwable, kind: PublicationKind): ReaderFailure = when (error) {
            is ReaderFailure -> error
            is ChekError -> Server(error)
            is java.util.zip.ZipException -> Damaged
            else -> Other(error.message)
        }
    }
}

/** A quiet failure with a way out, over the reader's background. */
@Composable
fun ReaderFailureView(
    failure: ReaderFailure,
    kind: PublicationKind,
    onRetry: (() -> Unit)?,
    onClose: () -> Unit,
    signedOutOf: String? = null,
    onSignIn: () -> Unit = {},
    /** Deletes a damaged file on this device from Chek, where trying again can't help and removing it can. */
    onDelete: (() -> Unit)? = null,
    title: String = "",
) {
    var confirmingDelete by remember { mutableStateOf(false) }
    if (confirmingDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete “$title”?") },
            text = { Text("Its file and reading position are deleted from this device.") },
            confirmButton = {
                TextButton(
                    onClick = { confirmingDelete = false; onDelete() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } },
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (signedOutOf != null) Icons.Outlined.Lock else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(if (signedOutOf != null) "Signed Out of $signedOutOf" else failure.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            when {
                // Trying again can't help a server that signed you out; signing in can.
                signedOutOf != null -> "Sign in to $signedOutOf to keep reading."
                onDelete != null -> "The file may be damaged or of a kind Chek doesn't support. You can delete it from Chek without affecting the original."
                else -> failure.message
            },
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.65f),
            textAlign = TextAlign.Center,
        )
        if (signedOutOf != null) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onSignIn, shapes = ButtonDefaults.shapes(), colors = filledButtonColors()) { Text("Sign In") }
        } else if (onDelete != null) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { confirmingDelete = true },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
            ) { Text("Delete from Chek") }
        } else if (onRetry != null && failure is ReaderFailure.Server) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onRetry, shapes = ButtonDefaults.shapes(), colors = filledButtonColors()) { Text("Try Again") }
        }
        TextButton(onClick = onClose, shapes = ButtonDefaults.shapes()) {
            Text(if (kind == PublicationKind.Comic) "Close Comic" else "Close Book")
        }
    }
}
