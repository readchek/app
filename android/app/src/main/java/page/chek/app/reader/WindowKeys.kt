package page.chek.app.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * Offers every key press to [onKey] while reading, such as the volume
 * buttons and a keyboard's arrows. A press it takes, by returning true, goes
 * no further.
 *
 * The window's callback sees keys before any view, so this works whether
 * the comic's pager or the book's WebView has focus. The callback is
 * wrapped only while the reader shows, and put back after.
 */
@Composable
fun WindowKeys(enabled: Boolean, onKey: (code: Int, shift: Boolean) -> Boolean) {
    val activity = LocalContext.current.findHostActivity() ?: return
    val key by rememberUpdatedState(onKey)
    DisposableEffect(activity, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val window = activity.window
        val original = window.callback
        // A press that was taken keeps its release too, so the volume never
        // changes and a control that just appeared isn't pressed by it.
        val taken = mutableSetOf<Int>()
        val wrapper = Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
        ) { _, method, args ->
            val event = args?.firstOrNull() as? KeyEvent
            val takes = method.name == "dispatchKeyEvent" && event != null && when {
                event.action != KeyEvent.ACTION_DOWN -> taken.remove(event.keyCode)
                // Alt, Ctrl and Meta make a key someone else's shortcut.
                // A held key goes on as it began: one that brought the controls
                // up doesn't go on to close the reader, and one pressed on a
                // control doesn't turn pages once that control has gone.
                event.repeatCount > 0 && event.keyCode !in taken -> false
                event.repeatCount > 0 && event.keyCode in pressedOnce -> true
                event.isAltPressed || event.isCtrlPressed || event.isMetaPressed -> false
                else -> key(event.keyCode, event.isShiftPressed).also { if (it) taken += event.keyCode else taken -= event.keyCode }
            }
            if (takes) {
                true
            } else {
                try {
                    if (args == null) method.invoke(original) else method.invoke(original, *args)
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
            }
        } as Window.Callback
        window.callback = wrapper
        onDispose {
            if (window.callback === wrapper) window.callback = original
        }
    }
}

/** Keys that act once however long they're held. */
private val pressedOnce = setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER)

internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
