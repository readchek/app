package page.chek.app.ui.components

import androidx.compose.ui.semantics.heading
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import page.chek.app.LocalApp
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import page.chek.app.nav.LocalRouter

/**
 * A tab's top bar: a standard Material top app bar, which is what Android
 * people expect. The big collapsing title is an iOS habit and looked out
 * of place here (Arya, 2026-12-25).
 *
 * While the sample library is open, the bar says so in its subtitle, so the
 * sample is never mistaken for the real thing a few taps in. iOS puts a
 * small capsule under its navigation bar; on Android the app bar's own
 * subtitle is where that kind of context goes. [showsSampleLabel] is false
 * where the title already names the sample.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChekLargeTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    showBack: Boolean = false,
    showsSampleLabel: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val router = LocalRouter.current
    val sampleOpen = showsSampleLabel && isSampleLibraryOpen()
    TopAppBar(
        title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        subtitle = { AnimatedVisibility(sampleOpen, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { SampleLibraryLabel() } },
        navigationIcon = { if (showBack) BackButton { router.back() } },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/**
 * A pushed screen's top bar, with a back button. A screen whose header
 * already shows the title passes [titleVisible] false until that header
 * scrolls away, so the name never shows twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChekTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    showBack: Boolean = true,
    titleVisible: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val router = LocalRouter.current
    TopAppBar(
        title = {
            AnimatedVisibility(titleVisible, enter = fadeIn(), exit = fadeOut()) {
                Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = { if (showBack) BackButton { router.back() } },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/** Whether the sample library is connected, which every tab's bar shows. */
@Composable
fun isSampleLibraryOpen(): Boolean {
    val accounts by LocalApp.current.servers.accounts.collectAsStateWithLifecycle()
    return accounts.any { it.isDemo }
}

/**
 * "Sample Library" with its sparkle, as a top bar's subtitle. A label, not
 * a control: closing the sample is in its More menu and in Settings.
 */
@Composable
fun SampleLibraryLabel(modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            "Sample Library",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}
