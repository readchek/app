package page.chek.app.shared

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import page.chek.app.data.api.ChekJson
import java.io.File
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.asChekError

/**
 * What a screen last showed from a server, kept in the cache folder so it
 * appears at once on launch and stands in when the server can't be
 * reached. It's remade on every answer, so losing it costs nothing.
 */
class Snapshot<T>(context: Context, path: String, private val serializer: KSerializer<T>) {
    private val file = File(context.cacheDir, "snapshots/$path")

    suspend fun read(): T? = withContext(Dispatchers.IO) {
        runCatching { ChekJson.decodeFromString(serializer, file.readText()) }.getOrNull()
    }

    suspend fun write(value: T) = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeText(ChekJson.encodeToString(serializer, value))
            part.renameTo(file)
        }
    }

    suspend fun delete() = withContext(Dispatchers.IO) { file.delete() }

    companion object {
        /** Forgets everything kept for an account, when it's removed or someone else signs in. */
        suspend fun deleteAll(context: Context, account: String) = withContext(Dispatchers.IO) {
            File(context.cacheDir, "snapshots/servers/$account").deleteRecursively()
        }
    }
}

/** A quiet line saying the screen shows the last answer, and why. */
@androidx.compose.runtime.Composable
fun StaleNotice(error: Throwable, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val chek = error.asChekError()
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.Icon(
            if (chek is ChekError.Offline) Icons.Outlined.CloudOff else Icons.Outlined.ErrorOutline,
            null,
            modifier = androidx.compose.ui.Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(chek.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
