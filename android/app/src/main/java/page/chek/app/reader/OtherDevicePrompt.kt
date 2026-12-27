package page.chek.app.reader

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlin.math.roundToInt

/** Asks whether to go to where another device is, when the server has a different place. */
@Composable
fun OtherDevicePrompt(session: ReaderSession) {
    val prompt = session.otherDevice ?: return
    val device = prompt.device
    val place = (prompt.locator.locations.totalProgression ?: prompt.locator.locations.progression)
        ?.let { "${(it * 100).roundToInt()}%" }
    val name = device ?: "Another device"
    // When it was saved, as iOS says it, so an old place isn't taken for a new one.
    val saved = prompt.updatedAt?.let { stamp ->
        runCatching {
            val millis = java.time.Instant.parse(stamp).toEpochMilli()
            android.text.format.DateUtils.getRelativeTimeSpanString(
                millis, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
            ).toString().replaceFirstChar { it.lowercase() }
        }.getOrNull()
    }
    val message = when {
        place != null && saved != null -> "$name was at $place, saved $saved."
        place != null -> "$name was at $place."
        saved != null -> "$name is further along, saved $saved."
        else -> "$name is further along."
    }
    AlertDialog(
        icon = { Icon(Icons.Outlined.Devices, contentDescription = null) },
        onDismissRequest = { session.keepThisDevice() },
        title = { Text(if (device != null) "Continue From $device?" else "Continue From Another Device?") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { session.useOtherDevice() }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { session.keepThisDevice() }) { Text("Not Now") } },
    )
}
