package page.chek.app.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow
import page.chek.app.nav.LocalRouter
import page.chek.app.ui.theme.Bricolage

/**
 * A tab's top bar: a large Bricolage title that collapses on scroll, the
 * one place the brand's type shows.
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
    LargeTopAppBar(
        title = { Text(title, fontFamily = Bricolage, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { if (showBack) BackButton { router.back() } },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/** A pushed screen's top bar, with a back button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChekTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    showBack: Boolean = true,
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

@Composable
fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}
