package page.chek.app.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import page.chek.app.LocalApp
import page.chek.app.settings.HiddenCommentersSheet
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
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
    /** The sheet's heading: Settings opens it as "Reading", as iOS calls it there. */
    title: String = "Appearance",
    /** Whether to offer turning comments off and showing hidden commenters again. */
    showsCommentSettings: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val app = LocalApp.current
    var showingHidden by remember { mutableStateOf(false) }
    if (showingHidden) HiddenCommentersSheet(onDismiss = { showingHidden = false })
    // A light scrim, as iOS leaves the page clear: changes show on it as they are made.
    ModalBottomSheet(onDismissRequest = onDismiss, scrimColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.12f)) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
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
                    ThemeSwatches(settings.theme) { theme -> onChange { it.copy(theme = theme) } }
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
                // A webtoon scrolls, so there's no page turn to choose.
                if (settings.readingMode != ReaderSettings.ReadingMode.Webtoon) {
                    Section("Page Turn") {
                        Choices(ReaderSettings.PageTurn.entries, settings.pageTurn, { it.label }) { turn -> onChange { it.copy(pageTurn = turn) } }
                    }
                    Section("Pages", footnote = settings.spreads.footnote) {
                        Choices(ReaderSettings.Spreads.entries, settings.spreads, { it.label }) { spreads -> onChange { it.copy(spreads = spreads) } }
                    }
                }
                Section("Background") {
                    ThemeSwatches(settings.theme, comic = true) { theme -> onChange { it.copy(theme = theme) } }
                }
            }
            if (isPaged) {
                SwitchRow("Turn Pages with Volume Buttons", turnsWithVolumeButtons, onTurnsWithVolumeButtons)
            }
            if (showsCommentSettings) {
                val showsComments by app.readerSettings.showsComments.collectAsState()
                val hidden by app.hiddenCommenters.all.collectAsState()
                val hiddenCount = hidden.values.sumOf { it.size }
                Section("Comments", footnote = "Comments come from each site and are read-only. To report one, use its menu to open it on its site.") {
                    Column {
                        SwitchRow("Show Comments", showsComments) { app.readerSettings.setShowsComments(it) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .clickable(role = Role.Button) { showingHidden = true }
                                .heightIn(min = 56.dp),
                        ) {
                            Text("Hidden Commenters", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            // A count only when there's someone to count.
                            if (hiddenCount > 0) {
                                Text("$hiddenCount", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(8.dp))
                            }
                            Icon(
                                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            // Not destructive: nothing is lost but a few choices.
            TextButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onChange { ReaderSettings(readingMode = it.readingMode) }
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Reset Appearance") }
            Spacer(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .toggleable(checked, role = Role.Switch) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .heightIn(min = 56.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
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

/**
 * The four page colors as round swatches with "Aa" in each, as on iOS:
 * the color is the choice, so it's shown rather than named only.
 */
@Composable
private fun ThemeSwatches(selected: ReaderSettings.BookTheme, comic: Boolean = false, onSelect: (ReaderSettings.BookTheme) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val systemDark = isSystemInDarkTheme()
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        ReaderSettings.BookTheme.entries.forEach { theme ->
            val isSelected = theme == selected
            val colors = ResolvedTheme.of(theme, systemDark || comic)
            val ring by animateDpAsState(if (isSelected) 3.dp else 1.dp, label = "ring")
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.large)
                    .selectable(isSelected, role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(theme)
                    }
                    .padding(vertical = 6.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .then(
                            if (theme == ReaderSettings.BookTheme.Automatic && !comic) {
                                // Auto is half each: the page follows the phone.
                                Modifier.background(
                                    Brush.linearGradient(
                                        0.5f to ResolvedTheme.Light.background, 0.5f to ResolvedTheme.Dark.background,
                                        start = Offset(0f, 0f), end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
                                    ),
                                )
                            } else {
                                Modifier.background(colors.background)
                            },
                        )
                        .border(
                            ring,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape,
                        ),
                ) {
                    if (theme == ReaderSettings.BookTheme.Automatic && !comic) {
                        Text("A", color = ResolvedTheme.Light.foreground, fontFamily = FontFamily.Serif, fontSize = 20.sp,
                            modifier = Modifier.offset(x = (-5).dp, y = (-3).dp))
                        Text("a", color = ResolvedTheme.Dark.foreground, fontFamily = FontFamily.Serif, fontSize = 20.sp,
                            modifier = Modifier.offset(x = 7.dp, y = 3.dp))
                    } else {
                        Text("Aa", color = colors.foreground, fontFamily = FontFamily.Serif, fontSize = 20.sp)
                    }
                }
                Text(
                    theme.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
