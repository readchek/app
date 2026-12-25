package page.chek.app.library

import android.app.Activity
import android.content.ClipDescription
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.platform.LocalContext

/**
 * Takes files dropped from another app, as on a tablet in split screen or
 * a Chromebook, the way iOS's library is a drop destination.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.bookDrop(onFiles: (List<Uri>) -> Unit): Modifier {
    val activity = LocalContext.current as? Activity
    val target = remember(activity, onFiles) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                // Reading another app's files needs its leave, asked per drop.
                activity?.requestDragAndDropPermissions(drag)
                val clip = drag.clipData ?: return false
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                if (uris.isEmpty()) return false
                onFiles(uris)
                return true
            }
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { event ->
            event.mimeTypes().any { it != ClipDescription.MIMETYPE_TEXT_PLAIN && it != ClipDescription.MIMETYPE_TEXT_HTML }
        },
        target = target,
    )
}
