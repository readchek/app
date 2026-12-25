package page.chek.app.reader

import androidx.compose.material3.AlertDialog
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
    AlertDialog(
        onDismissRequest = { session.keepThisDevice() },
        title = { Text(if (device != null) "Continue From $device?" else "Continue From Another Device?") },
        text = { Text(if (place != null) "$name was at $place." else "$name is further along.") },
        confirmButton = { TextButton(onClick = { session.useOtherDevice() }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { session.keepThisDevice() }) { Text("Not Now") } },
    )
}
