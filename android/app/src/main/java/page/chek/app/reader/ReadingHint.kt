package page.chek.app.reader

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Shown once, the first time the reader opens: where to tap to turn
 * pages and to show the controls, since nothing else says so.
 */
@Composable
fun ReadingHint(isScrolled: Boolean, onShow: () -> Unit) {
    // Its taps are TalkBack's to take, so there they aren't how to read.
    if (rememberKeepsControls()) return
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("reader", Context.MODE_PRIVATE) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (preferences.getBoolean("hasShownHint", false)) return@LaunchedEffect
        // After the page is there, so the hint explains what's on screen.
        delay(1_000)
        onShow()
        visible = true
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Dismiss") {
                    visible = false
                    preferences.edit().putBoolean("hasShownHint", true).apply()
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                if (isScrolled) "Scroll to read. Tap the middle for controls." else "Tap the sides or swipe to turn. Tap the middle for controls.",
                style = MaterialTheme.typography.bodyMedium,
                // On a snackbar's own colors: the dimmed page still shows
                // through a plain scrim, and white text on it isn't readable.
                color = MaterialTheme.colorScheme.inverseOnSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 32.dp, end = 32.dp, bottom = 120.dp)
                    .widthIn(max = 480.dp)
                    .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.medium)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
    }
}
