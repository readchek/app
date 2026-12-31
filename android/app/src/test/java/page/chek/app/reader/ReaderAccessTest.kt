package page.chek.app.reader

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import page.chek.app.data.api.Locator
import kotlin.math.roundToInt

/** What TalkBack, Switch Access and a keyboard get from the reader. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReaderAccessTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val turns = mutableListOf<String>()
    private val navigator = object : ReaderNavigator {
        override fun next() { turns += "next" }
        override fun previous() { turns += "previous" }
        override fun goToProgression(progression: Double) = Unit
        override fun goTo(locator: Locator) = Unit
    }

    /** Asks the slider for one step forward, as TalkBack works it out from what the slider says of itself. */
    private fun stepForward() {
        val config = compose.onNodeWithContentDescription("Position").fetchSemanticsNode().config
        val info = config[SemanticsProperties.ProgressBarRangeInfo]
        val range = info.range.endInclusive - info.range.start
        val step = if (info.steps > 0) range / (info.steps + 1) else range / 20
        compose.onNodeWithContentDescription("Position").performSemanticsAction(SemanticsActions.SetProgress) { it(info.current + step) }
    }

    @Test
    fun aPageSaysWhichItIsAndOffersWhatItsTapsDo() {
        var toggled = 0
        compose.setContent {
            Box(Modifier.size(200.dp).readerPage(pageName(listOf(3, 4)), { toggled++ }) { navigator })
        }
        val page = compose.onNodeWithContentDescription("Pages 4 and 5")
        page.assertIsDisplayed()
        page.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, toggled)
        val actions = page.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Next page", "Previous page"), actions.map { it.label })
        actions.forEach { it.action() }
        assertEquals(listOf("next", "previous"), turns)
    }

    @Test
    fun theSliderMovesOnePageForEachStep() {
        for (count in listOf(2, 4, 20, 300)) assertEquals(count - 1, pagesReached(count))
    }

    /** The page one step from the one before the last. */
    private fun pagesReached(count: Int): Int {
        value = (count - 2).toFloat() / (count - 1)
        pages = count
        if (!shown) showSlider()
        compose.waitForIdle()
        stepForward()
        compose.waitForIdle()
        val config = compose.onNodeWithContentDescription("Position").fetchSemanticsNode().config
        assertEquals("$count of $count", config.getOrNull(SemanticsProperties.StateDescription))
        return (value * (count - 1)).roundToInt()
    }

    private fun showSlider() {
        compose.setContent {
            ReaderSlider(
                value = value,
                spoken = "${(value * (pages - 1)).roundToInt() + 1} of $pages",
                pages = pages,
                firstPage = firstPage,
                chrome = ReaderChrome(Color.White, Color.Black),
                enabled = true,
                navigator = { navigator },
                onValueChange = { value = it },
                onValueChangeFinished = { moves++ },
            )
        }
        shown = true
    }

    private var value by mutableFloatStateOf(0f)
    private var pages by mutableIntStateOf(2)
    private var firstPage by mutableStateOf<Int?>(null)
    private var moves = 0
    private var shown = false

    @Test
    fun aStepSmallerThanAPageStillMoves() {
        assertEquals(1, steppedPage(0, 0.05f, 4))
        assertEquals(2, steppedPage(3, 2.95f, 4))
        assertEquals(3, steppedPage(3, 3.4f, 4))
    }

    @Test
    fun arrowsTurnTheWayThePagesRun() {
        assertEquals(ReaderKey.Next, readerKey(KeyEvent.KEYCODE_DPAD_RIGHT, false, rightToLeft = false, volumeButtons = false))
        assertEquals(ReaderKey.Previous, readerKey(KeyEvent.KEYCODE_DPAD_RIGHT, false, rightToLeft = true, volumeButtons = false))
    }

    @Test
    fun shiftTurnsSpaceBackAndLeavesTheArrowsToABooksText() {
        assertEquals(ReaderKey.Previous, readerKey(KeyEvent.KEYCODE_SPACE, false, rightToLeft = false, volumeButtons = false, shift = true))
        assertNull(readerKey(KeyEvent.KEYCODE_DPAD_RIGHT, false, rightToLeft = false, volumeButtons = false, shift = true))
    }

    @Test
    fun aStepBackLeavesTheWholeSpread() {
        // Pages 4 and 5 are showing, so back is page 3, and on is page 6.
        assertEquals(2, steppedPage(4, 3f, 9, first = 3))
        assertEquals(5, steppedPage(4, 5f, 9, first = 3))
        // Past the end, back is the last page.
        assertEquals(8, steppedPage(8, 7f, 9, first = 9))
    }

    @Test
    fun anArrowOnTheSliderMovesOnePage() {
        value = 1f / 19
        pages = 20
        showSlider()
        val slider = compose.onNodeWithContentDescription("Position")
        slider.requestFocus()
        slider.performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals(2, (value * 19).roundToInt())
        slider.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals(1, (value * 19).roundToInt())
    }

    @Test
    fun aHeldKeyGoesOnAsItBegan() {
        val heard = mutableListOf<Int>()
        var takes = true
        compose.setContent { WindowKeys(enabled = true) { code, _ -> heard += code; takes } }
        compose.waitForIdle()
        val window = compose.activity.window
        fun press(code: Int, repeat: Int) = window.callback.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, repeat))
        // Escape acts once. An arrow goes on turning pages.
        press(KeyEvent.KEYCODE_ESCAPE, 0); press(KeyEvent.KEYCODE_ESCAPE, 1)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 0); press(KeyEvent.KEYCODE_DPAD_RIGHT, 1)
        assertEquals(listOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT), heard)
        // One that began on a control stays the control's.
        heard.clear(); takes = false
        press(KeyEvent.KEYCODE_DPAD_UP, 0); takes = true; press(KeyEvent.KEYCODE_DPAD_UP, 1)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_UP), heard)
    }

    @Test
    fun pressingOnFromFinishedStaysThere() {
        value = 1f
        pages = 6
        firstPage = 6
        showSlider()
        val slider = compose.onNodeWithContentDescription("Position")
        slider.requestFocus()
        slider.performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals(0, moves)
        slider.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals(1, moves)
    }

    @Test
    fun keysBelongToTheControlsWhileTheyShow() {
        for (code in listOf(KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            assertNull(readerKey(code, controlsShown = true, rightToLeft = false, volumeButtons = false))
        }
        assertEquals(ReaderKey.Next, readerKey(KeyEvent.KEYCODE_PAGE_DOWN, true, rightToLeft = false, volumeButtons = false))
        assertEquals(ReaderKey.ShowControls, readerKey(KeyEvent.KEYCODE_TAB, false, rightToLeft = false, volumeButtons = false))
        assertEquals(ReaderKey.ShowControls, readerKey(KeyEvent.KEYCODE_ESCAPE, false, rightToLeft = false, volumeButtons = false))
        assertEquals(ReaderKey.Close, readerKey(KeyEvent.KEYCODE_ESCAPE, true, rightToLeft = false, volumeButtons = false))
    }

    @Test
    fun volumeButtonsKeepTheVolumeUntilTheyreAskedToTurnPages() {
        assertNull(readerKey(KeyEvent.KEYCODE_VOLUME_DOWN, false, rightToLeft = false, volumeButtons = false))
        assertEquals(ReaderKey.Next, readerKey(KeyEvent.KEYCODE_VOLUME_DOWN, true, rightToLeft = false, volumeButtons = true))
    }
}
