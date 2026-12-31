package page.chek.app.shared

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CompletableDeferred
import page.chek.app.data.servers.LocalNetworkPermission
import page.chek.app.ui.components.EmptyState

/** Asks for the local network when a library is on it, and only then. */
class LocalNetworkAccess(private val context: Context, private val launch: () -> Unit) {
    private var answer: CompletableDeferred<Boolean>? = null

    val isGranted get() = LocalNetworkPermission.isGranted(context)

    suspend fun isMissing(host: String): Boolean = LocalNetworkPermission.isMissing(context, host)

    /** Shows Android's own question and waits for the answer. */
    suspend fun ask(): Boolean {
        val waiting = answer ?: CompletableDeferred<Boolean>().also { answer = it; launch() }
        return waiting.await()
    }

    internal fun answered(granted: Boolean) {
        answer?.complete(granted)
        answer = null
    }

    /** Chek's page in Android's settings, the way back after saying no. */
    fun openSettings() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
}

/** Shown for a library at home that Android doesn't let Chek reach. */
@Composable
fun LocalNetworkRefused(openSettings: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        title = "Chek Can't Reach Your Network",
        message = "This library is on your own network. Allow Nearby devices for Chek in Android's settings.",
        actionLabel = "Open Settings",
        onAction = openSettings,
        modifier = modifier,
    )
}

@Composable
fun rememberLocalNetworkAccess(): LocalNetworkAccess {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<LocalNetworkAccess>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        holder[0]?.answered(granted)
    }
    return remember(context) {
        LocalNetworkAccess(context) { launcher.launch(LocalNetworkPermission.NAME) }.also { holder[0] = it }
    }
}
