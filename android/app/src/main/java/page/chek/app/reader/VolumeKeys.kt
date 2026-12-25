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
 * Turns pages with the volume buttons while [enabled]: down for the next
 * page, up for the previous one, as Android readers do.
 *
 * The window's callback sees keys before any view, so this works whether
 * the comic's pager or the book's WebView has focus. The callback is
 * wrapped only while the reader shows, and put back after.
 */
@Composable
fun VolumeKeyPaging(enabled: Boolean, onNext: () -> Unit, onPrevious: () -> Unit) {
    val activity = LocalContext.current.findHostActivity() ?: return
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    DisposableEffect(activity, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val window = activity.window
        val original = window.callback
        val wrapper = Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
        ) { _, method, args ->
            val event = args?.firstOrNull() as? KeyEvent
            if (method.name == "dispatchKeyEvent" && event != null &&
                (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            ) {
                // Both the press and the release are kept, so the volume never changes.
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) next() else previous()
                }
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

internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
