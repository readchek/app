package page.chek.app.shared

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lines of text past this width get hard to follow, so lists stop growing on tablets. */
val ReadableWidth = 720.dp

/** How wide a form's fields grow on a tablet, so they read like a phone's instead of spanning the window. */
val FormWidth = 560.dp

/** Centers a list or form and caps its width on large screens. */
fun Modifier.readableWidth(max: Dp = ReadableWidth): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)

/**
 * A Scaffold's padding without its bottom edge. The bottom goes into a
 * list's content padding instead, so rows scroll under the gesture bar
 * when the navigation rail leaves it uncovered.
 */
@Composable
fun PaddingValues.withoutBottom(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        top = calculateTopPadding(),
        end = calculateEndPadding(direction),
    )
}

/** Content padding for a list that scrolls to the screen's bottom edge. */
fun PaddingValues.bottomOnly(extra: Dp = 0.dp): PaddingValues = PaddingValues(bottom = calculateBottomPadding() + extra)

/**
 * The smallest a cover gets in a grid. Wide windows get larger covers
 * rather than a wall of small ones.
 */
@Composable
fun gridCoverMinWidth(compact: Dp): Dp {
    val width = LocalConfiguration.current.screenWidthDp
    return when {
        width >= 840 -> compact * 1.4f
        width >= 600 -> compact * 1.2f
        else -> compact
    }
}
