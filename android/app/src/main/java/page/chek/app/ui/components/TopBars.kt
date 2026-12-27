package page.chek.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChekLargeTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    showBack: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val router = LocalRouter.current
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}
