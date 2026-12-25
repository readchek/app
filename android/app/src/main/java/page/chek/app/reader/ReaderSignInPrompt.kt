package page.chek.app.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import page.chek.app.LocalApp

/**
 * Offers to sign in again when the server a publication is read from ends
 * its session mid-read. Signing in happens outside the reader, which
 * closes first with your place saved, so you pick up where you were.
 */
@Composable
fun ReaderSignInPrompt(session: ReaderSession, onSignIn: (accountId: String) -> Unit) {
    val app = LocalApp.current
    val accounts by app.servers.accounts.collectAsState()
    val accountId = session.item.ref.serverId
    // A publication that's all on the device needs no session to read.
    val account = accountId?.takeIf { session.item.content !is ReadingContent.LocalFile }
        ?.let { id -> accounts.firstOrNull { it.id == id } }
    // The store drops a token without a new account list to tell of it, so
    // the token is looked for again now and then; it's one file check.
    val hasToken by produceState(true, account?.id) {
        val id = account?.id ?: return@produceState
        while (true) {
            value = app.servers.isSignedIn(id)
            delay(3_000)
        }
    }
    val isSignedOut = account != null && !hasToken && session.phase is ReaderPhase.Ready
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = isSignedOut,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 112.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Signed Out of ${account?.name.orEmpty()}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Sign in to keep reading.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { account?.let { onSignIn(it.id) } }) { Text("Sign In") }
                }
            }
        }
    }
}
