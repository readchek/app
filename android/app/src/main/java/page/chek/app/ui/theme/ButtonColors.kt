package page.chek.app.ui.theme

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable

/** A filled button's colors, whose text reads in dark mode too. Use these rather than Material's own. */
@Composable
fun filledButtonColors(): ButtonColors {
    val colors = LocalChekColors.current
    return ButtonDefaults.buttonColors(containerColor = colors.fill, contentColor = colors.onFill)
}

/** The same for one choice of several, filled while it's picked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun choiceButtonColors(): ToggleButtonColors {
    val colors = LocalChekColors.current
    return ToggleButtonDefaults.colors(checkedContainerColor = colors.fill, checkedContentColor = colors.onFill)
}
