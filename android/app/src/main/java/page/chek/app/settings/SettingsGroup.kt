package page.chek.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import page.chek.app.ui.theme.choiceButtonColors

/** The outer corners of a group of rows, as Android 16's Settings rounds them. */
internal val GroupShape = RoundedCornerShape(24.dp)

/** The corners between rows inside a group. */
internal val GroupRowShape = RoundedCornerShape(4.dp)

/**
 * A group of settings rows in the Android 16 style: each row its own tile,
 * small gaps between them, and the group's outer corners rounded large.
 */
@Composable
internal fun SettingsGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(GroupShape),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/** The connected toggle-button shapes for the button at [index] of [count]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun connectedShapes(index: Int, count: Int): ToggleButtonShapes = when (index) {
    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

/**
 * A connected button group that picks one of [options], the expressive
 * replacement for a segmented button row.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> ChoiceButtonGroup(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true },
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = value == selected,
                onCheckedChange = { if (value != selected) onSelect(value) },
                enabled = enabled(value),
                shapes = connectedShapes(index, options.size),
                colors = choiceButtonColors(),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
            ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/**
 * Makes one row of a lazy list a tile of a group, for lists whose rows are
 * separate items: large corners at the group's ends, small ones between rows.
 */
internal fun Modifier.groupedRow(index: Int, count: Int): Modifier = composed {
    val outer = 24.dp
    val inner = 4.dp
    val shape = RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == count - 1) outer else inner,
        bottomEnd = if (index == count - 1) outer else inner,
    )
    this
        .padding(start = 16.dp, end = 16.dp, bottom = if (index == count - 1) 0.dp else 4.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer)
}

/** Colors for a `ListItem` drawn on a [groupedRow] tile. */
@Composable
internal fun groupedItemColors(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)
