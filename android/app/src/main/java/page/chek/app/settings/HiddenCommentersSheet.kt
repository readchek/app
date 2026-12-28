package page.chek.app.settings

import androidx.compose.material.icons.outlined.PersonOff

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import page.chek.app.LocalApp
import page.chek.app.reader.hiddenCommenters
import page.chek.app.ui.components.EmptyState

/** People whose comments you've hid, by site, each with a way to show them again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HiddenCommentersSheet(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val hidden by app.hiddenCommenters.all.collectAsStateWithLifecycle()
    val sites = hidden.filterValues { it.isNotEmpty() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("Hidden Commenters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            if (sites.isEmpty()) {
                EmptyState(
                    title = "Nobody Hidden",
                    message = "Hide someone from a comment's menu, and they're listed here.",
                    icon = Icons.Outlined.VisibilityOff,
                    modifier = Modifier.padding(vertical = 32.dp),
                )
            } else {
                sites.keys.sorted().forEach { site ->
                    SectionHeader(site)
                    SettingsGroup {
                        sites.getValue(site).sorted().forEach { name ->
                            SettingsRow(name, icon = Icons.Outlined.PersonOff, trailing = {
                                TextButton(onClick = { app.hiddenCommenters.setHidden(false, name, site) }) { Text("Show") }
                            })
                        }
                    }
                }
                SectionFooter("Their comments stay hidden on this device.")
            }
        }
    }
}
