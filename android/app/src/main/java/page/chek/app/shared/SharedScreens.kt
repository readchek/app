package page.chek.app.shared

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.asChekError
import page.chek.app.data.servers.ServerAccount
import page.chek.app.nav.AppRouter
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekLargeTopBar

/** The libraries shared with you. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val order by app.libraryOrder.order.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ServerEdit?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                ChekLargeTopBar("Shared", scrollBehavior) {
                    IconButton(onClick = { router.push(Routes.AddServer) }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add Shared Library")
                    }
                }
                DemoBanner()
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (accounts.isEmpty()) {
            SharedEmptyState(Modifier.padding(padding))
        } else {
            LazyColumn(contentPadding = padding, modifier = Modifier.readableWidth().fillMaxSize()) {
                val sorted = app.libraryOrder.sorted(accounts, order)
                itemsIndexed(sorted, key = { _, it -> it.id }) { index, account ->
                    ServerRow(
                        account,
                        signedIn = app.servers.isSignedIn(account.id),
                        onEdit = { editing = it },
                        modifier = Modifier.animateItem(),
                        onMove = if (sorted.size > 1) ({ by -> app.libraryOrder.move(account.id, by, accounts) }) else null,
                        canMoveUp = index > 0,
                        canMoveDown = index < sorted.lastIndex,
                    )
                }
            }
        }
    }
    ServerEditDialogs(editing, onDismiss = { editing = null })
}

/** A server's name with your account under it, or that you're signed out. */
@Composable
fun ServerRow(
    account: ServerAccount,
    signedIn: Boolean,
    onEdit: (ServerEdit) -> Unit,
    modifier: Modifier = Modifier,
    onMove: ((Int) -> Unit)? = null,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
) {
    val router = LocalRouter.current
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        ListItem(
            modifier = Modifier.combinedClickable(
                onClick = { router.push(Routes.Server(account.id)) },
                onLongClick = { menu = true },
            ),
            leadingContent = {
                Icon(
                    if (account.isDemo) Icons.Outlined.AutoAwesome else Icons.Outlined.AccountBalance,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            headlineContent = { Text(account.name) },
            supportingContent = {
                // The demo is a temporary account, which its row says rather
                // than naming a user nobody signed in as.
                Text(
                    when {
                        account.isDemo -> "Temporary"
                        !signedIn -> "Signed Out"
                        else -> "${account.userName} · ${hostOf(account)}"
                    },
                )
            },
            trailingContent = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (onMove != null) {
                // Your own order, like the iOS app's drag to reorder.
                DropdownMenuItem(
                    text = { Text("Move Up") },
                    leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
                    enabled = canMoveUp,
                    onClick = { menu = false; onMove(-1) },
                )
                DropdownMenuItem(
                    text = { Text("Move Down") },
                    leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
                    enabled = canMoveDown,
                    onClick = { menu = false; onMove(1) },
                )
                HorizontalDivider()
            }
            ServerMenuItems(account, signedIn, onEdit = onEdit, onDone = { menu = false })
        }
    }
}

private fun hostOf(account: ServerAccount): String =
    runCatching { java.net.URI(account.baseUrl).host }.getOrNull() ?: account.baseUrl

/** What shared libraries are, with the two ways to get one. */
@Composable
private fun SharedEmptyState(modifier: Modifier = Modifier) {
    val router = LocalRouter.current
    val sample = rememberSampleLibraryOpener()
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Group, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("No Shared Libraries", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            "Add a library someone shares with you to read its books and comics here, or open the sample library to look around.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 400.dp),
        )
        FilledTonalButton(onClick = { router.push(Routes.AddServer) }, modifier = Modifier.padding(top = 8.dp)) {
            Text("Add Shared Library")
        }
        TextButton(onClick = sample.open, enabled = !sample.isOpening) {
            if (sample.isOpening) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text("Try the Sample Library")
        }
    }
    sample.Dialog()
}

/** Where opening the sample library is. */
sealed interface SampleOpening {
    data object Idle : SampleOpening
    data object Opening : SampleOpening
    data class Failed(val message: String) : SampleOpening
}

class SampleLibraryOpener(
    private val app: AppContainer,
    private val router: AppRouter,
    private val launch: (suspend () -> Unit) -> Unit,
) {
    var phase by mutableStateOf<SampleOpening>(SampleOpening.Idle)
        private set
    val isOpening get() = phase == SampleOpening.Opening

    /** Signs in to the demo server and goes straight to it. */
    val open: () -> Unit = {
        if (!isOpening) {
            phase = SampleOpening.Opening
            launch {
                phase = try {
                    val account = app.servers.addDemo()
                    router.push(Routes.Server(account.id))
                    SampleOpening.Idle
                } catch (e: Throwable) {
                    val error = e.asChekError()
                    SampleOpening.Failed(error.recovery ?: error.title)
                }
            }
        }
    }

    @Composable
    fun Dialog() {
        val failed = phase as? SampleOpening.Failed ?: return
        AlertDialog(
            onDismissRequest = { phase = SampleOpening.Idle },
            confirmButton = { TextButton(onClick = { phase = SampleOpening.Idle }) { Text("OK") } },
            title = { Text("Couldn't Open Sample Library") },
            text = { Text(failed.message) },
        )
    }
}

@Composable
fun rememberSampleLibraryOpener(): SampleLibraryOpener {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    return remember(app, router) { SampleLibraryOpener(app, router) { block -> scope.launch { block() } } }
}
