package page.chek.app.ui.theme

import android.app.Application
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Text on a filled button reads: 4.5 to 1, in every theme, light and dark. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ButtonColorsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun textOnAFilledButtonReads() {
        val ratios = mutableMapOf<String, Float>()
        rule.setContent {
            for (theme in AppTheme.entries) for (mode in listOf(ColorMode.Light, ColorMode.Dark)) {
                ChekTheme(theme, mode) {
                    val button = filledButtonColors()
                    val choice = choiceButtonColors()
                    ratios["$theme $mode button"] = contrast(button.containerColor, button.contentColor)
                    ratios["$theme $mode choice"] = contrast(choice.checkedContainerColor, choice.checkedContentColor)
                }
            }
        }
        rule.waitForIdle()
        println(ratios)
        assertTrue(ratios.size == 8)
        assertTrue("$ratios", ratios.values.all { it >= 4.5f })
    }

    private fun contrast(one: androidx.compose.ui.graphics.Color, other: androidx.compose.ui.graphics.Color): Float {
        val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
