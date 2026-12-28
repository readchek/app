package page.chek.app.reader

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import page.chek.app.data.api.Rights

/**
 * The terms an openly licensed book came with, as its source gave them:
 * the license, the credit it asks for and where the book is from.
 */
@Composable
fun RightsSection(rights: Rights) {
    val context = LocalContext.current
    val open: (Uri) -> Unit = { uri -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
    val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    Column {
        rights.license?.let { license ->
            val url = safeRightsLink(rights.licenseUrl)
            ListItem(
                headlineContent = { Text("License") },
                trailingContent = {
                    Text(
                        license,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (url != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                colors = colors,
                modifier = if (url != null) Modifier.clickable { open(url) } else Modifier,
            )
        }
        rights.attribution?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        safeRightsLink(rights.sourceUrl)?.let { url ->
            ListItem(
                headlineContent = { Text("Visit the Book's Page", color = MaterialTheme.colorScheme.primary) },
                leadingContent = { Icon(Icons.Outlined.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                colors = colors,
                modifier = Modifier.clickable { open(url) },
            )
        }
        Text(
            "This book is shared openly by the site it comes from, on these terms.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        )
    }
}

/** Only secure web links are followed, since they come from a site. */
private fun safeRightsLink(string: String?): Uri? {
    val uri = string?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
    return uri.takeIf { it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrEmpty() }
}
