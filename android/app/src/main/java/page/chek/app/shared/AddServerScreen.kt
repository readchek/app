package page.chek.app.shared

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.IconButton

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.asChekError
import page.chek.app.data.servers.NoLibraryException
import page.chek.app.data.servers.ServerAccount
import page.chek.app.data.servers.ServerStore
import page.chek.app.data.servers.findLibrary
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.theme.LocalChekColors
import page.chek.app.ui.theme.filledButtonColors

/** A failure shown under the fields it's about. */
data class FormFailure(val title: String, val message: String? = null, val opensSettings: Boolean = false) {
    /** Whether it's about the user name or password rather than the address. */
    val isCredential get() = title == INCORRECT || title == ALREADY_ADDED

    companion object {
        const val INCORRECT = "Incorrect User Name or Password"
        const val ALREADY_ADDED = "Already Added"
    }
}

sealed interface FormPhase {
    data object Editing : FormPhase
    data object Connecting : FormPhase
    data class Failed(val failure: FormFailure) : FormPhase
}

/** Checks the server answers, then signs in, with each failure in words. */
private suspend fun ServerStore.connect(
    savedUrl: String,
    name: String?,
    user: String,
    password: String,
    existingId: String?,
): ServerAccount {
    val other = accounts.value.firstOrNull {
        it.id != existingId && existingId != null && it.baseUrl == savedUrl && it.userName.equals(user, ignoreCase = true)
    }
    if (other != null) throw FormException(FormFailure(FormFailure.ALREADY_ADDED, "You're signed in as $user in “${other.name}”."))
    // Where it answers now: a library that has since moved to https:// is signed in to there.
    val baseUrl = locate(listOf(savedUrl.toHttpUrl())).toString()
    return try {
        signIn(baseUrl, name, user, password, existingId)
    } catch (e: ChekError.Unauthorized) {
        // A server nobody has set up yet refuses every password, right or not.
        if (anonymousClient(baseUrl).needsSetup()) {
            throw FormException(FormFailure("This Library Isn't Set Up Yet", "Open ${baseUrl.trimEnd('/')}/admin in a browser to make its first account, then sign in here."))
        }
        throw FormException(FormFailure(FormFailure.INCORRECT))
    } catch (e: ChekError.Server) {
        if (e.status == 429) throw FormException(FormFailure("Too Many Attempts", "Wait a minute, then try again."))
        throw FormException(FormFailure(e.title, e.recovery))
    } catch (e: FormException) {
        throw e
    } catch (e: Throwable) {
        val error = e.asChekError()
        throw FormException(FormFailure(error.title, error.recovery))
    }
}

/** The first of [addresses] a library answers at, or why none does. */
private suspend fun ServerStore.locate(addresses: List<HttpUrl>): HttpUrl = try {
    findLibrary(addresses) { anonymousClient(it.toString()).checkHealth() }
} catch (e: NoLibraryException) {
    throw FormException(FormFailure(e.failure.title, e.failure.message))
}

/** Asks for the local network if [host] needs it, and stops with the way to allow it if you say no. */
private suspend fun LocalNetworkAccess.require(host: String) {
    if (isMissing(host) && !ask()) {
        throw FormException(FormFailure(
            "Chek Can't Reach Your Network",
            "This library is on your own network. Allow Nearby devices for Chek in Android's settings, then try again.",
            opensSettings = true,
        ))
    }
}

private class FormException(val failure: FormFailure) : Exception(failure.title)

/** Adds a library someone shares with you: its address, your user name and your password. */
@Composable
fun AddServerScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    // Kept through a rotation; the password isn't, so it's never written down.
    var address by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf<FormPhase>(FormPhase.Editing) }
    val localNetwork = rememberLocalNetworkAccess()
    val addressFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val canConnect = phase != FormPhase.Connecting && address.isNotBlank() && user.isNotBlank() && password.isNotEmpty()
    val failure = (phase as? FormPhase.Failed)?.failure

    fun connect() {
        if (!canConnect) return
        phase = FormPhase.Connecting
        scope.launch {
            phase = try {
                val typed = ChekClient.parseAddress(address)
                typed.firstOrNull()?.let { localNetwork.require(it.host) }
                val baseUrl = app.servers.locate(typed).toString()
                val existing = app.servers.accounts.value.firstOrNull {
                    it.baseUrl == baseUrl && it.userName.equals(user.trim(), ignoreCase = true)
                }
                val account = app.servers.connect(baseUrl, displayName.trim().ifEmpty { null }, user.trim(), password, existing?.id)
                router.nav.navigate(Routes.Server(account.id)) {
                    popUpTo<Routes.AddServer> { inclusive = true }
                }
                FormPhase.Editing
            } catch (e: FormException) {
                // Back to the field at fault, so fixing it is one tap fewer.
                runCatching { if (e.failure.isCredential) passwordFocus.requestFocus() else addressFocus.requestFocus() }
                FormPhase.Failed(e.failure)
            }
        }
    }

    // Typing again after a failure means you're fixing it.
    fun edited() {
        if (phase is FormPhase.Failed) phase = FormPhase.Editing
    }

    Scaffold(
        topBar = {
            ChekTopBar("Add Shared Library")
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).readableWidth(FormWidth).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                address, { address = it; edited() },
                label = { Text("Address") },
                placeholder = { Text("books.example.com") },
                singleLine = true,
                isError = failure != null && !failure.isCredential,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().focusRequester(addressFocus),
            )
            OutlinedTextField(
                displayName, { displayName = it },
                label = { Text("Library Name (Optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            if (failure != null && !failure.isCredential) FormError(failure, localNetwork::openSettings)
            else Footnote("Enter the address you were given. A name helps tell libraries apart and is only shown on this device. Without one, the library goes by its address.")
            CredentialFields(user, { user = it; edited() }, password, { password = it; edited() }, failure?.takeIf { it.isCredential }, passwordFocus, ::connect)
            if (failure != null && failure.isCredential) FormError(failure, localNetwork::openSettings)
            else Footnote("Your password is sent only to this library.")
            ConnectButton(phase, "Add", canConnect, ::connect)
        }
    }
    LaunchedEffect(Unit) { runCatching { addressFocus.requestFocus() } }
}

/** Signs in to a library you've already added: again after its session ended, or as someone else. */
@Composable
fun SignInScreen(route: Routes.SignIn) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val account = remember(route.accountId) { app.servers.account(route.accountId) }
    var user by remember { mutableStateOf(if (route.changeUser) "" else account?.userName.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf<FormPhase>(FormPhase.Editing) }
    val localNetwork = rememberLocalNetworkAccess()
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val canSignIn = phase != FormPhase.Connecting && user.isNotBlank() && password.isNotEmpty()
    val failure = (phase as? FormPhase.Failed)?.failure
    val title = if (route.changeUser) "Change User" else "Sign In"

    fun signIn() {
        if (!canSignIn || account == null) return
        phase = FormPhase.Connecting
        scope.launch {
            phase = try {
                val before = account.userName
                localNetwork.require(account.baseUrl.toHttpUrl().host)
                app.servers.connect(account.baseUrl, null, user.trim(), password, account.id)
                // Someone else now: the last person's things on this device go.
                if (route.changeUser && !before.equals(user.trim(), ignoreCase = true)) app.forgetPerson(account.id)
                router.back()
                FormPhase.Editing
            } catch (e: FormException) {
                runCatching { if (e.failure.title == FormFailure.ALREADY_ADDED) userFocus.requestFocus() else passwordFocus.requestFocus() }
                FormPhase.Failed(e.failure)
            }
        }
    }

    fun edited() {
        if (phase is FormPhase.Failed) phase = FormPhase.Editing
    }

    Scaffold(
        topBar = {
            ChekTopBar(title)
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (account == null) {
            EmptyState("Library Removed", "This library has been removed.", modifier = Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).readableWidth(FormWidth).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Which library, as a quiet grouped row above the fields.
            GroupedItem(0, 1, inset = 0.dp) {
                ListItem(
                    overlineContent = { Text("Library") },
                    headlineContent = { Text(account.name) },
                    leadingContent = { Icon(Icons.Outlined.AccountBalance, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = groupedListItemColors(),
                )
            }
            CredentialFields(
                user, { user = it; edited() }, password, { password = it; edited() },
                failure, passwordFocus, ::signIn, userFocus,
            )
            when {
                failure != null -> FormError(failure, localNetwork::openSettings)
                route.changeUser -> Footnote("You stay signed in as ${account.userName} until this works. Places and downloads kept on this device for ${account.userName} are then removed. Their reading positions stay on the library.")
            }
            ConnectButton(phase, "Sign In", canSignIn, ::signIn)
        }
    }
    LaunchedEffect(Unit) {
        runCatching { if (route.changeUser) userFocus.requestFocus() else passwordFocus.requestFocus() }
    }
}

@Composable
private fun CredentialFields(
    user: String,
    onUser: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    failure: FormFailure?,
    passwordFocus: FocusRequester,
    onGo: () -> Unit,
    userFocus: FocusRequester = remember { FocusRequester() },
) {
    var showsPassword by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        user, onUser,
        label = { Text("User Name") },
        singleLine = true,
        isError = failure?.title == FormFailure.ALREADY_ADDED,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
        // Marked for autofill, so a password manager offers the saved account.
        modifier = Modifier.fillMaxWidth().focusRequester(userFocus).semantics { contentType = ContentType.Username },
    )
    OutlinedTextField(
        password, onPassword,
        label = { Text("Password") },
        singleLine = true,
        isError = failure?.title == FormFailure.INCORRECT,
        visualTransformation = if (showsPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { showsPassword = !showsPassword }) {
                Icon(
                    if (showsPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (showsPassword) "Hide Password" else "Show Password",
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus).semantics { contentType = ContentType.Password },
    )
}

/**
 * The form's primary action: a full-width shape-morphing button that shows
 * the loading indicator in place of its label while connecting.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectButton(phase: FormPhase, label: String, enabled: Boolean, onClick: () -> Unit) {
    val connecting = phase == FormPhase.Connecting
    Button(
        onClick = onClick,
        enabled = enabled || connecting,
        shapes = ButtonDefaults.shapes(),
        colors = filledButtonColors(),
        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = ButtonDefaults.MediumContainerHeight),
    ) {
        AnimatedContent(connecting, label = "connect") { busy ->
            if (busy) LoadingIndicator(Modifier.size(28.dp), color = LocalChekColors.current.onFill)
            else Text(label, style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
        }
    }
}

@Composable
private fun Footnote(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An error in words alone: the color says it's an error. */
@Composable
private fun FormError(failure: FormFailure, onOpenSettings: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(failure.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        failure.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (failure.opensSettings) TextButton(onOpenSettings) { Text("Open Settings") }
    }
}
