@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package page.chek.app.sources

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import page.chek.app.settings.SettingsSwitch
import page.chek.app.shared.readableWidth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import page.chek.app.settings.groupedRow
import page.chek.app.settings.groupedItemColors
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.LocalApp
import page.chek.app.data.api.AvailableExtension
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.ExtensionRepository
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.ServerSettings
import page.chek.app.data.api.addRepository
import page.chek.app.data.api.asChekError
import page.chek.app.data.api.availableExtensions
import page.chek.app.data.api.extensionRepositories
import page.chek.app.data.api.installExtension
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.api.refreshRepository
import page.chek.app.data.api.removeRepository
import page.chek.app.data.api.setRepositoryCredentials
import page.chek.app.data.api.saveServerSettings
import page.chek.app.data.api.serverSettings
import page.chek.app.data.api.uninstallExtension
import page.chek.app.data.servers.DemoMode
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.ErrorState
import page.chek.app.ui.components.LoadState
import page.chek.app.ui.components.LoadingState

/** What Sites shows for one library. */
data class ExtensionsContent(
    val available: List<AvailableExtension>,
    val installed: List<InstalledExtension>,
    val repositories: List<ExtensionRepository>,
    /** Null from a server older than its settings. */
    val settings: ServerSettings?,
    val isAdmin: Boolean,
) {
    /** Admins add to the list everyone sees; others add their own once the admin allows it. */
    val canAddRepositories: Boolean get() = isAdmin || settings?.allowAnyRepository == true

    /** Admins manage every repository; others only the ones they added. */
    fun canManage(repository: ExtensionRepository) = isAdmin || !repository.allowListed
}

/** A failure to show in a dialog. */
data class Failure(val title: String, val message: String?, val asks: RepositorySignIn.Kind? = null)

/** Owns Sites' content and the changes running on it, one at a time per extension. */
@Stable
class ExtensionsModel(private val app: AppContainer, val account: String) {
    var state by mutableStateOf<LoadState<ExtensionsContent>>(LoadState.Loading)
        private set
    var changing by mutableStateOf(emptySet<String>())
        private set
    var removingRepositories by mutableStateOf(emptySet<Long>())
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    var failure by mutableStateOf<Failure?>(null)

    val isDemo get() = account == DemoMode.ACCOUNT_ID
    private val loaded get() = (state as? LoadState.Loaded)?.value

    suspend fun load() {
        try {
            val content = app.servers.withSession(account) { client ->
                coroutineScope {
                    val available = async { client.availableExtensions() }
                    val installed = async { client.installedExtensions() }
                    val repositories = async { client.extensionRepositories() }
                    // Missing settings only hide the admin's switch.
                    val settings = async { client.serverSettings() }
                    val me = async { client.me() }
                    ExtensionsContent(available.await(), installed.await(), repositories.await(), settings.await(), me.await().isAdmin)
                }
            }
            state = LoadState.Loaded(content)
            app.siteUpdates.noteInstalled(content.installed, account)
        } catch (e: ChekError.NotFound) {
            state = LoadState.Failed(SitesUnavailable)
        } catch (e: Exception) {
            if (loaded == null) state = LoadState.Failed(e.asChekError())
        }
    }

    /** Has the server read every repository again, then reloads, so new sites show up. */
    suspend fun refresh() {
        isRefreshing = true
        try {
            for (repository in loaded?.repositories.orEmpty()) {
                runCatching { app.servers.withSession(account) { it.refreshRepository(repository.id) } }
            }
            load()
        } finally {
            isRefreshing = false
        }
    }

    suspend fun install(item: AvailableExtension) = change(item.id) { app.servers.withSession(account) { it.installExtension(item.id, item.repositoryId) } }

    suspend fun uninstall(id: String) = change(id) { app.servers.withSession(account) { it.uninstallExtension(id) } }

    private suspend fun change(id: String, operation: suspend () -> Unit) {
        if (id in changing) return
        changing = changing + id
        try {
            operation()
        } catch (e: Exception) {
            failure = describeChange(e.asChekError())
        } finally {
            changing = changing - id
        }
        load()
    }

    /** Adds a repository, giving back why it couldn't, for the form to show. */
    suspend fun addRepository(address: String, signIn: RepositorySignIn = RepositorySignIn()): Failure? {
        try {
            app.servers.withSession(account) { it.addRepository(address.trim(), signIn.credentials) }
        } catch (e: Exception) {
            return describe(e.asChekError())
        }
        load()
        return null
    }

    /** Replaces or removes how the server signs in to [repository]. */
    suspend fun setSignIn(signIn: RepositorySignIn, repository: ExtensionRepository): Failure? {
        try {
            app.servers.withSession(account) { it.setRepositoryCredentials(repository.id, signIn.credentials) }
        } catch (e: Exception) {
            return describe(e.asChekError())
        }
        load()
        return null
    }

    suspend fun remove(repository: ExtensionRepository) {
        if (repository.id in removingRepositories) return
        removingRepositories = removingRepositories + repository.id
        try {
            app.servers.withSession(account) { it.removeRepository(repository.id) }
        } catch (e: Exception) {
            failure = describe(e.asChekError())
        } finally {
            removingRepositories = removingRepositories - repository.id
        }
        load()
    }

    suspend fun setAllowAnyRepository(allow: Boolean) {
        // The switch moves at once; the reload sets it back if the server didn't take it.
        loaded?.let { state = LoadState.Loaded(it.copy(settings = it.settings?.copy(allowAnyRepository = allow))) }
        try {
            app.servers.withSession(account) { it.saveServerSettings(ServerSettings(allow)) }
        } catch (e: Exception) {
            failure = describe(e.asChekError())
        }
        load()
    }

    /** Why adding, updating or removing a site didn't work, as iOS words it. */
    private fun describeChange(error: ChekError): Failure {
        val server = error as? ChekError.Server
        return when {
            server?.status == 403 && server.code == "demo_account" -> Failure("Sites Can't Be Added to the Sample Library", null)
            server?.status == 403 -> Failure("Site Turned Off", null)
            server?.status == 422 && server.code?.startsWith("repository_") == true ->
                Failure("Repository Refused the Download", "Check its sign-in details under Repositories.")
            // A bad download and a bad answer from the repository look the same from here: not now, maybe later.
            server?.status == 422 || server?.status == 502 -> Failure("Couldn't Add Site", "Try again later.")
            else -> Failure(error.title, error.recovery)
        }
    }

    private fun describe(error: ChekError): Failure {
        val server = error as? ChekError.Server
        return when {
            server?.code == "repository_needs_token" ->
                Failure("Private Repository", "Sign in with a token. For a private GitHub repository, use a fine-grained token that can read its contents.", RepositorySignIn.Kind.Token)
            server?.code == "repository_needs_password" ->
                Failure("Private Repository", "Sign in with its user name and password.", RepositorySignIn.Kind.Password)
            server?.code == "repository_needs_credentials" ->
                Failure("Private Repository", "Sign in with the headers its host asks for, such as a Cloudflare Access service token's ID and secret.", RepositorySignIn.Kind.Header)
            server?.code == "repository_credentials_refused" ->
                Failure("Sign-In Details Refused", "Check the details and that they still have access to the repository.")
            server?.code == "demo_account" ->
                Failure("Sample Library Can't Be Changed", "Add a shared library of your own to add repositories.")
            server?.code == "repository_not_allowed" ->
                Failure("Only the Administrator Can Add Repositories", "Ask them to turn on “Anyone Can Add Repositories”.")
            server?.status == 403 -> Failure("Only the Administrator Can Change This Repository", null)
            server?.status == 400 -> Failure("Check the Address", "Repositories use HTTPS.")
            server?.status == 409 -> Failure("Repository Already Added", null)
            server?.status == 502 -> Failure("Couldn't Read Repository", "Check the address and that it contains an index.json file.")
            else -> Failure(error.title, error.recovery)
        }
    }

    private object SitesUnavailable : Exception("Sites Not Available")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsScreen(route: Routes.Extensions) {
    val app = LocalApp.current
    val model = remember(route.accountId) { ExtensionsModel(app, route.accountId) }
    val scope = rememberCoroutineScope()
    val checking by app.siteUpdates.checking.collectAsState()
    var addingRepository by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(route.accountId) {
        model.load()
        // Opening Sites is when someone wants to see what's new.
        app.siteUpdates.check(route.accountId, force = false)
        if (app.siteUpdates.isAutomatic(route.accountId)) model.load()
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { ChekTopBar("Sites", scrollBehavior) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val state = model.state) {
                LoadState.Loading -> LoadingState()
                is LoadState.Failed -> if (state.error.message == "Sites Not Available") {
                    EmptyState(
                        title = "Sites Not Available",
                        message = "This library needs a newer version of Chek before sites can be added. Ask its administrator.",
                        icon = Icons.Outlined.Language,
                    )
                } else {
                    ErrorState(state.error, onRetry = { scope.launch { model.load() } })
                }
                is LoadState.Loaded -> RefreshBox(
                    isRefreshing = model.isRefreshing,
                    onRefresh = { scope.launch { model.refresh() } },
                ) {
                    ExtensionsList(
                        content = state.value,
                        model = model,
                        isChecking = route.accountId in checking,
                        onAddRepository = { addingRepository = true },
                    )
                }
            }
        }
    }

    if (addingRepository) {
        AddRepositoryDialog(model, onDismiss = { addingRepository = false })
    }
    model.failure?.let { failure ->
        AlertDialog(
            onDismissRequest = { model.failure = null },
            confirmButton = { TextButton(onClick = { model.failure = null }) { Text("OK") } },
            title = { Text(failure.title) },
            text = failure.message?.let { { Text(it) } },
        )
    }
}

@Composable
private fun ExtensionsList(
    content: ExtensionsContent,
    model: ExtensionsModel,
    isChecking: Boolean,
    onAddRepository: () -> Unit,
) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val installed = content.installed.associateBy { it.id }
    val offered = content.available.map { it.id }.toSet()
    // Installed from a repository that's gone, so no listing shows it; it still needs a way to be removed.
    val orphans = content.installed.filter { it.id !in offered }
    val toAdd = content.available.filter { it.id !in installed }
    val pending = app.siteUpdates.pending.collectAsState().value[model.account] ?: 0
    var automatic by remember { mutableStateOf(app.siteUpdates.isAutomatic(model.account)) }

    LazyColumn(Modifier.readableWidth().fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (isChecking) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).groupedRow(0, 1)) {
                    ListItem(
                        headlineContent = { Text("Checking for new sites and updates…", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        leadingContent = { LoadingIndicator(Modifier.size(32.dp)) },
                        colors = groupedItemColors(),
                    )
                }
            }
        }
        if (content.installed.isEmpty() && toAdd.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 64.dp)) {
                    EmptyState(
                        title = "No Sites",
                        message = "The library's administrator hasn't added any sites yet.",
                        icon = Icons.Outlined.Language,
                    )
                }
            }
        }
        val yours = content.installed.filter { it.id in offered }
        if (yours.isNotEmpty()) {
            header("Your Sites")
            val showUpdateAll = pending > 0 && !automatic
            val count = yours.size + if (showUpdateAll) 1 else 0
            itemsIndexed(yours, key = { _, it -> "installed/" + it.id }) { index, site ->
                val listing = content.available.firstOrNull { it.id == site.id }
                InstalledRow(
                    modifier = Modifier.groupedRow(index, count),
                    site = site,
                    listing = listing,
                    isChanging = site.id in model.changing,
                    canChange = !model.isDemo,
                    onOpen = { router.push(Routes.Source(model.account, site.id, site.name)) },
                    onUpdate = { listing?.let { scope.launch { model.install(it) } } },
                    onRemove = { scope.launch { model.uninstall(site.id) } },
                )
            }
            if (showUpdateAll) {
                item(key = "update-all") {
                    ListItem(
                        modifier = Modifier.groupedRow(count - 1, count),
                        colors = groupedItemColors(),
                        headlineContent = { Text(if (pending == 1) "1 update available" else "$pending updates available") },
                        trailingContent = {
                            FilledTonalButton(
                                onClick = { scope.launch { app.siteUpdates.updateAll(model.account); model.load() } },
                                shapes = ButtonDefaults.shapes(),
                            ) { Text("Update All") }
                        },
                    )
                }
            }
            footer("Sites you add appear on Home and in Search on all your devices.")
        }
        if (toAdd.isNotEmpty() && !model.isDemo) {
            header("Add Sites")
            itemsIndexed(toAdd, key = { _, it -> "available/" + it.listingId }) { index, item ->
                ListItem(
                    modifier = Modifier.groupedRow(index, toAdd.size),
                    colors = groupedItemColors(),
                    headlineContent = { Text(item.name) },
                    supportingContent = { Text(details(item, null), maxLines = 2) },
                    trailingContent = {
                        if (item.id in model.changing) {
                            LoadingIndicator(Modifier.size(32.dp))
                        } else {
                            FilledTonalButton(
                                onClick = { scope.launch { model.install(item) } },
                                enabled = item.isSupported,
                                shapes = ButtonDefaults.shapes(),
                            ) { Text("Add") }
                        }
                    },
                )
            }
        }
        if (orphans.isNotEmpty()) {
            header("No Longer Offered")
            itemsIndexed(orphans, key = { _, it -> "orphan/" + it.id }) { index, site ->
                ListItem(
                    colors = groupedItemColors(),
                    modifier = Modifier.groupedRow(index, orphans.size).clickable { router.push(Routes.Source(model.account, site.id, site.name)) },
                    headlineContent = { Text(site.name) },
                    supportingContent = { Text("Version ${site.version} · ${if (site.usable) "No Longer Updated" else "Turned Off"}") },
                    trailingContent = {
                        if (site.id in model.changing) {
                            LoadingIndicator(Modifier.size(32.dp))
                        } else if (!model.isDemo) {
                            TextButton(onClick = { scope.launch { model.uninstall(site.id) } }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }
                    },
                )
            }
            footer("These sites still work but no longer receive updates.")
        }
        if (!model.isDemo) {
            header("Updates")
            item {
                ListItem(
                    colors = groupedItemColors(),
                    modifier = Modifier.groupedRow(0, 1).clickable {
                        automatic = !automatic
                        scope.launch { app.siteUpdates.setAutomatic(model.account, automatic); model.load() }
                    },
                    headlineContent = { Text("Update Sites Automatically") },
                    trailingContent = {
                        SettingsSwitch(checked = automatic, onCheckedChange = {
                            automatic = it
                            scope.launch { app.siteUpdates.setAutomatic(model.account, it); model.load() }
                        })
                    },
                )
            }
        }
        if (!model.isDemo && (content.canAddRepositories || content.repositories.isNotEmpty())) {
            repositories(content, model, onAddRepository)
        }
    }
}

private fun LazyListScope.repositories(content: ExtensionsContent, model: ExtensionsModel, onAdd: () -> Unit) {
    header("Repositories")
    val count = content.repositories.size + if (content.canAddRepositories) 1 else 0
    itemsIndexed(content.repositories, key = { _, it -> "repo/" + it.id }) { index, repository ->
        RepositoryRow(repository, model, canManage = content.canManage(repository), modifier = Modifier.groupedRow(index, count))
    }
    if (content.canAddRepositories) {
        item {
            ListItem(
                colors = groupedItemColors(),
                modifier = Modifier.groupedRow(count - 1, count).clickable(onClick = onAdd),
                headlineContent = { Text("Add Repository", color = MaterialTheme.colorScheme.primary) },
                leadingContent = { Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary) },
            )
        }
    }
    footer(
        if (content.isAdmin) "Repositories you add are available to everyone with access to this library."
        else "Repositories you add are visible only to you."
    )
    val settings = content.settings
    if (content.isAdmin && settings != null) {
        item {
            val scope = rememberCoroutineScope()
            ListItem(
                colors = groupedItemColors(),
                modifier = Modifier.padding(top = 16.dp).groupedRow(0, 1),
                headlineContent = { Text("Anyone Can Add Repositories") },
                supportingContent = { Text("Lets everyone with access to this library add repositories that only they can see.") },
                trailingContent = {
                    SettingsSwitch(checked = settings.allowAnyRepository, onCheckedChange = { scope.launch { model.setAllowAnyRepository(it) } })
                },
            )
        }
    }
}

@Composable
private fun RepositoryRow(repository: ExtensionRepository, model: ExtensionsModel, canManage: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf(false) }
    var signingIn by remember { mutableStateOf(false) }
    val sites = if (repository.extensionCount == 1) "1 site" else "${repository.extensionCount} sites"
    ListItem(
        modifier = modifier,
        colors = groupedItemColors(),
        headlineContent = {
            Row {
                Text(repositoryName(repository))
                if (repository.hasCredentials == true) {
                    Icon(Icons.Outlined.Lock, "Private", Modifier.padding(start = 4.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        supportingContent = {
            when {
                repository.fetchError != null -> Text(repository.fetchError, color = MaterialTheme.colorScheme.error, maxLines = 3)
                repository.fetchedAt == null -> Text("Not checked yet. Pull down to refresh.")
                else -> Text(if (repository.allowListed) "$sites · Added by the administrator" else "$sites · Added by you")
            }
        },
        trailingContent = {
            if (repository.id in model.removingRepositories) {
                LoadingIndicator(Modifier.size(32.dp))
            } else if (canManage) {
                Row {
                    IconButton(onClick = { signingIn = true }) { Icon(Icons.Outlined.Key, "Sign-In Details") }
                    IconButton(onClick = { confirming = true }) { Icon(Icons.Outlined.Delete, "Remove") }
                }
            }
        },
    )
    if (signingIn) {
        RepositorySignInDialog(repository, model, onDismiss = { signingIn = false })
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Remove “${repositoryName(repository)}”?") },
            text = { Text(if (repository.allowListed) "Sites from it are removed for everyone." else "Sites from it are removed too.") },
            confirmButton = {
                TextButton(onClick = { confirming = false; scope.launch { model.remove(repository) } }) {
                    Text("Remove Repository", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AddRepositoryDialog(model: ExtensionsModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var signIn by remember { mutableStateOf(RepositorySignIn()) }
    var phase by remember { mutableStateOf<AddPhase>(AddPhase.Editing(null)) }
    val adding = phase is AddPhase.Adding
    AlertDialog(
        onDismissRequest = { if (!adding) onDismiss() },
        title = { Text("Add Repository") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        // Typing again after a failure means you're fixing it.
                        if (phase is AddPhase.Editing) phase = AddPhase.Editing(null)
                    },
                    label = { Text("Address") },
                    placeholder = { Text("chek.page/extensions") },
                    singleLine = true,
                    enabled = !adding,
                    modifier = Modifier.fillMaxWidth(),
                )
                RepositorySignInFields(signIn, onChange = { signIn = it }, enabled = !adding)
                (phase as? AddPhase.Editing)?.failure?.let { FailureText(it) }
            }
        },
        confirmButton = {
            if (adding) {
                LoadingIndicator(Modifier.size(36.dp))
            } else {
                TextButton(enabled = address.isNotBlank() && signIn.isComplete, onClick = {
                    phase = AddPhase.Adding
                    scope.launch {
                        val failure = model.addRepository(address, signIn)
                        if (failure == null) onDismiss() else {
                            // Straight to the fields the repository asked for.
                            failure.asks?.let { signIn = signIn.copy(kind = it) }
                            phase = AddPhase.Editing(failure)
                        }
                    }
                }) { Text("Add") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !adding) { Text("Cancel") } },
    )
}

/** Replaces or removes how the server signs in to a repository. What's saved is never sent back, so it starts empty. */
@Composable
private fun RepositorySignInDialog(repository: ExtensionRepository, model: ExtensionsModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hasCredentials = repository.hasCredentials == true
    var signIn by remember { mutableStateOf(RepositorySignIn(kind = if (hasCredentials) RepositorySignIn.Kind.Token else RepositorySignIn.Kind.None)) }
    var phase by remember { mutableStateOf<AddPhase>(AddPhase.Editing(null)) }
    val saving = phase is AddPhase.Adding
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Sign-In Details") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                Text(repositoryName(repository), style = MaterialTheme.typography.bodyLarge)
                if (hasCredentials) {
                    Text(
                        "Its saved details aren't shown. Enter new ones to replace them, or choose None to remove them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RepositorySignInFields(signIn, onChange = { signIn = it }, enabled = !saving)
                (phase as? AddPhase.Editing)?.failure?.let { FailureText(it) }
            }
        },
        confirmButton = {
            if (saving) {
                LoadingIndicator(Modifier.size(36.dp))
            } else {
                // Choosing None for a public repository changes nothing.
                TextButton(enabled = signIn.isComplete && (signIn.kind != RepositorySignIn.Kind.None || hasCredentials), onClick = {
                    phase = AddPhase.Adding
                    scope.launch {
                        val failure = model.setSignIn(signIn, repository)
                        if (failure == null) onDismiss() else {
                            failure.asks?.let { signIn = signIn.copy(kind = it) }
                            phase = AddPhase.Editing(failure)
                        }
                    }
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") } },
    )
}

@Composable
private fun FailureText(failure: Failure) {
    androidx.compose.foundation.layout.Column {
        Text(failure.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
        failure.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

private sealed interface AddPhase {
    data class Editing(val failure: Failure?) : AddPhase
    data object Adding : AddPhase
}

@Composable
private fun InstalledRow(
    site: InstalledExtension,
    listing: AvailableExtension?,
    isChanging: Boolean,
    canChange: Boolean,
    onOpen: () -> Unit,
    onUpdate: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val canUpdate = listing != null && listing.isSupported && listing.version != site.version
    val haptics = LocalHapticFeedback.current
    ListItem(
        colors = groupedItemColors(),
        // A long press offers Remove, as iOS's context menu does.
        modifier = modifier.combinedClickable(
            onClick = onOpen,
            onLongClickLabel = if (canChange) "More" else null,
            onLongClick = if (canChange && !isChanging) ({ haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true }) else null,
        ),
        headlineContent = { Text(site.name) },
        supportingContent = { Text(listing?.let { details(it, site) } ?: "Version ${site.version}", maxLines = 2) },
        trailingContent = {
            when {
                isChanging -> LoadingIndicator(Modifier.size(32.dp))
                !canChange -> Icon(Icons.Outlined.Check, "Added", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Row {
                    if (canUpdate) FilledTonalButton(onClick = onUpdate, shapes = ButtonDefaults.shapes()) {
                        Text("Update", Modifier.semantics { contentDescription = "Update ${site.name}" })
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${site.name}") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                // Destructive, so it reads in the error color as iOS's destructive role does.
                                text = { Text("Remove", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; onRemove() },
                            )
                        }
                    }
                }
            }
        },
    )
}

/** The site it reads from, which is what people know it by, and the version. */
private fun details(item: AvailableExtension, installed: InstalledExtension?): String {
    val site = item.sites.firstOrNull { !it.startsWith("*") } ?: item.sites.firstOrNull()
    val version = if (installed != null && item.isSupported && installed.version != item.version) {
        "Version ${installed.version}, update to ${item.version}"
    } else {
        "Version ${installed?.version ?: item.version}"
    }
    val needsServer = installed?.blockedUpdate?.let { "Version ${it.version} needs Chek ${it.minServer} or newer" }
        ?: if (!item.isSupported) item.minServer?.let { "Needs Chek $it or newer" } ?: "Needs a newer Chek" else null
    return listOfNotNull(site, version, needsServer).joinToString(" · ")
}

/** What the repository calls itself, else its site, or `owner/repo` for one on GitHub. */
private fun repositoryName(repository: ExtensionRepository): String {
    repository.name?.let { return it }
    val url = runCatching { java.net.URI(repository.url) }.getOrNull() ?: return repository.url
    val host = url.host ?: return repository.url
    val path = url.path.orEmpty().split('/').filter { it.isNotEmpty() }
    return if (host == "raw.githubusercontent.com" && path.size >= 2) "${path[0]}/${path[1]}" else host
}

internal fun LazyListScope.header(title: String) {
    item(key = "header/$title") {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
        )
    }
}

internal fun LazyListScope.footer(text: String) {
    item(key = "footer/$text") {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 4.dp),
        )
    }
}
