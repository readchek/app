package page.chek.app.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Text settings for books; reading direction and layout for comics. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppearanceSheet(
    settings: ReaderSettings,
    isBook: Boolean,
    onChange: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    isPaged: Boolean = true,
    turnsWithVolumeButtons: Boolean = false,
    onTurnsWithVolumeButtons: (Boolean) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            if (isBook) {
                Section("Text Size") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val sizes = ReaderSettings.sizes
                        FilledTonalIconButton(
                            onClick = { onChange { it.copy(fontScale = step(it.fontScale, -1)) } },
                            shapes = IconButtonDefaults.shapes(),
                            enabled = settings.fontScale > sizes.first() + 0.001,
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("A", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            "${(settings.fontScale * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(64.dp),
                        )
                        FilledTonalIconButton(
                            onClick = { onChange { it.copy(fontScale = step(it.fontScale, 1)) } },
                            shapes = IconButtonDefaults.shapes(),
                            enabled = settings.fontScale < sizes.last() - 0.001,
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("A", fontSize = 22.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Section("Theme") {
                    Choices(ReaderSettings.BookTheme.entries, settings.theme, { it.label }) { theme -> onChange { it.copy(theme = theme) } }
                }
                Section("Font") {
                    Choices(ReaderSettings.BookFont.entries, settings.font, { it.label }) { font -> onChange { it.copy(font = font) } }
                }
                Section("Line Spacing") {
                    Choices(ReaderSettings.LineSpacing.entries, settings.lineSpacing, { it.label }) { spacing -> onChange { it.copy(lineSpacing = spacing) } }
                }
                Section("Margins") {
                    Choices(ReaderSettings.Margins.entries, settings.margins, { it.label }) { margins -> onChange { it.copy(margins = margins) } }
                }
            } else {
                Section("Read As", footnote = settings.readingMode.footnote) {
                    Choices(ReaderSettings.ReadingMode.entries, settings.readingMode, { it.label }) { mode -> onChange { it.copy(readingMode = mode) } }
                }
                if (settings.readingMode != ReaderSettings.ReadingMode.Webtoon) {
                    Section("Pages", footnote = settings.spreads.footnote) {
                        Choices(ReaderSettings.Spreads.entries, settings.spreads, { it.label }) { spreads -> onChange { it.copy(spreads = spreads) } }
                    }
                }
                Section("Background") {
                    Choices(ReaderSettings.BookTheme.entries, settings.theme, { it.label }) { theme -> onChange { it.copy(theme = theme) } }
                }
            }
            if (isPaged) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Turn Pages with Volume Buttons", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = turnsWithVolumeButtons, onCheckedChange = onTurnsWithVolumeButtons)
                }
            }
            Spacer(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
        }
    }
}

private fun step(scale: Double, by: Int): Double {
    val sizes = ReaderSettings.sizes
    val index = sizes.indexOfFirst { it >= scale - 0.001 }.let { if (it < 0) 2 else it }
    return sizes[(index + by).coerceIn(0, sizes.lastIndex)]
}

@Composable
private fun Section(title: String, footnote: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        content()
        if (footnote != null) {
            Text(footnote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    ConnectedChoices(options, selected, label, onSelect = onSelect)
}
