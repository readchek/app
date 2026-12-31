package page.chek.app.reader

import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Whether TalkBack is exploring by touch, so the controls should stay up:
 * the tap in the middle of the page that shows them is TalkBack's to take.
 */
@Composable
fun rememberKeepsControls(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java) ?: return false
    var exploring by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return exploring
}

/**
 * Tells accessibility services what a page is and what it does. Its taps are
 * read from where the finger lands, which TalkBack, Switch Access and Voice
 * Access can't see or do.
 */
fun Modifier.readerPage(description: String, onControls: () -> Unit, navigator: () -> ReaderNavigator?): Modifier =
    semantics(mergeDescendants = true) {
        contentDescription = description
        onClick("show or hide the controls") { onControls(); true }
        pageTurns(navigator)
    }

/** Turning the page, as actions a service lists for what has focus. */
fun SemanticsPropertyReceiver.pageTurns(navigator: () -> ReaderNavigator?) {
    customActions = listOf(
        CustomAccessibilityAction("Next page") { navigator()?.next(); true },
        CustomAccessibilityAction("Previous page") { navigator()?.previous(); true },
    )
}

/** "Page 4", or "Pages 4 and 5" for a spread. [pages] count from 0. */
fun pageName(pages: List<Int>): String =
    if (pages.size > 1) "Pages ${pages.first() + 1} and ${pages.last() + 1}" else "Page ${(pages.firstOrNull() ?: 0) + 1}"

/**
 * The page a slider lands on when it's asked for [target] from [current],
 * both counted from 0. A step smaller than a page still moves by one, or a
 * short comic's slider would never leave its page.
 *
 * [current] is the last page showing and [first] the first. A step back
 * leaves from the first, or it would land on the other page of the same
 * spread and go nowhere.
 */
fun steppedPage(current: Int, target: Float, count: Int, first: Int = current): Int {
    val page = if (target > current) ceil(target) else floor(target) - (current - first)
    return page.toInt().coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** What a hardware key does while reading. */
enum class ReaderKey { Next, Previous, ShowControls, Close }

/**
 * A keyboard's keys while reading. With the controls up, the arrows and
 * Space belong to them, and Page Up and Page Down still turn the page.
 * Escape brings them up, then closes the reader, as on iOS. With Shift,
 * only Space and Tab mean anything here: a book selects text with the rest.
 */
fun readerKey(
    keyCode: Int,
    controlsShown: Boolean,
    rightToLeft: Boolean,
    volumeButtons: Boolean,
    shift: Boolean = false,
): ReaderKey? = when (keyCode) {
    KeyEvent.KEYCODE_SPACE -> (if (shift) ReaderKey.Previous else ReaderKey.Next).takeIf { !controlsShown }
    KeyEvent.KEYCODE_TAB -> ReaderKey.ShowControls.takeIf { !controlsShown }
    else -> if (shift) null else unshiftedKey(keyCode, controlsShown, rightToLeft, volumeButtons)
}

private fun unshiftedKey(keyCode: Int, controlsShown: Boolean, rightToLeft: Boolean, volumeButtons: Boolean) = when (keyCode) {
    KeyEvent.KEYCODE_VOLUME_DOWN -> ReaderKey.Next.takeIf { volumeButtons }
    KeyEvent.KEYCODE_VOLUME_UP -> ReaderKey.Previous.takeIf { volumeButtons }
    KeyEvent.KEYCODE_PAGE_DOWN -> ReaderKey.Next
    KeyEvent.KEYCODE_PAGE_UP -> ReaderKey.Previous
    KeyEvent.KEYCODE_ESCAPE -> if (controlsShown) ReaderKey.Close else ReaderKey.ShowControls
    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER ->
        ReaderKey.ShowControls.takeIf { !controlsShown }
    KeyEvent.KEYCODE_DPAD_DOWN -> ReaderKey.Next.takeIf { !controlsShown }
    KeyEvent.KEYCODE_DPAD_UP -> ReaderKey.Previous.takeIf { !controlsShown }
    KeyEvent.KEYCODE_DPAD_RIGHT -> (if (rightToLeft) ReaderKey.Previous else ReaderKey.Next).takeIf { !controlsShown }
    KeyEvent.KEYCODE_DPAD_LEFT -> (if (rightToLeft) ReaderKey.Next else ReaderKey.Previous).takeIf { !controlsShown }
    else -> null
}
