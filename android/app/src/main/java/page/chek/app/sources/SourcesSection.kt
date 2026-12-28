package page.chek.app.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Row
import page.chek.app.LocalApp
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.shared.GroupedItem
import page.chek.app.shared.groupedListItemColors

/**
 * The sites added to a library, each leading to what it offers, and a row
 * for adding more, as iOS lists them on a library's page. Loaded each time
 * the page shows, so a site added on the Sites screen is there on return.
 */
@Composable
fun SourcesSection(accountId: String, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val sources by produceState<List<InstalledExtension>?>(null, accountId) {
        value = runCatching { app.servers.withSession(accountId) { it.installedExtensions() } }.getOrNull()
    }
    val list = sources.orEmpty()
    val count = list.size + 1
    Column(modifier) {
        list.forEachIndexed { index, source ->
            GroupedItem(index, count) {
                ListItem(
                    modifier = Modifier.clickable { router.push(Routes.Source(accountId, source.id, source.name)) },
                    leadingContent = { Icon(Icons.Outlined.Public, null, tint = MaterialTheme.colorScheme.primary) },
                    // Only the name dims when the site is off; the symbol keeps its tint.
                    headlineContent = {
                        Text(source.name, color = if (source.usable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // The version running, and the one waiting, so an update is plain before and after.
                            Text(
                                when {
                                    !source.usable -> "Off"
                                    source.update != null -> "${source.version} → ${source.update}"
                                    else -> source.version
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
                        }
                    },
                    colors = groupedListItemColors(),
                )
            }
        }
        val updates = list.count { it.update != null }
        GroupedItem(list.size, count) {
            ListItem(
                modifier = Modifier.clickable { router.push(Routes.Extensions(accountId)) },
                // Adding is a plus; managing what's there is an edit.
                leadingContent = {
                    Icon(if (list.isEmpty()) Icons.Outlined.Add else Icons.Outlined.Edit, null, tint = MaterialTheme.colorScheme.primary)
                },
                headlineContent = { Text(if (list.isEmpty()) "Add Sites" else "Manage Sites") },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (updates > 0) {
                            Text(
                                if (updates == 1) "1 update" else "$updates updates",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
                    }
                },
                colors = groupedListItemColors(),
            )
        }
    }
}
