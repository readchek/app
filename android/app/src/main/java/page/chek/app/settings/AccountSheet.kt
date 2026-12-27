package page.chek.app.settings

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import page.chek.app.sources.siteUpdates
import page.chek.app.shared.forgetPerson
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekError
import page.chek.app.data.api.asChekError
import page.chek.app.data.servers.ServerAccount
import page.chek.app.data.servers.withSession
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes

/** One shared library's details, with signing out and removing it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountSheet(account: ServerAccount, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val signedIn = app.servers.isSignedIn(account.id)
    var name by remember(account.id) { mutableStateOf(account.name) }
    var confirmingRemoval by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Saved as the sheet goes, as iOS saves the name when its form closes.
    DisposableEffect(account.id) {
        onDispose {
            val trimmed = name.trim()
            if (!account.isDemo && trimmed.isNotEmpty() && trimmed != account.name) app.servers.rename(account.id, trimmed)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(account.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            if (!account.isDemo) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            SettingsGroup {
                SettingsRow("Address", supporting = account.baseUrl)
                SettingsRow("User Name", supporting = account.userName)
            }

            if (signedIn) ContentRatingsSection(account)

            if (!account.isDemo && signedIn) SiteUpdatesSection(account)

            if (account.isDemo) {
                SettingsGroup(Modifier.padding(top = 24.dp)) {
                    SettingsRow("Close Sample Library", icon = Icons.Outlined.Close, accent = true, onClick = {
                        scope.launch { app.forgetPerson(account.id); app.servers.remove(account.id); onDismiss() }
                    })
                }
                SectionFooter("The sample library stays until you close it.")
            } else {
                SectionHeader("Account")
                SettingsGroup { if (signedIn) {
                    SettingsRow("Change User", accent = true, onClick = {
                        onDismiss()
                        router.push(Routes.SignIn(account.id, changeUser = true))
                    })
                    SettingsRow("Sign Out", accent = true, onClick = { scope.launch { app.servers.signOut(account.id) } })
                } else {
                    SettingsRow("Sign In", accent = true, onClick = {
                        onDismiss()
                        router.push(Routes.SignIn(account.id))
                    })
                }
                SettingsRow("Remove Library", destructive = true, onClick = { confirmingRemoval = true }) }
                SectionFooter("Removing it deletes its downloads from this device. Your reading positions are kept on the library.")
            }
        }
    }

    if (confirmingRemoval) {
        AlertDialog(
            onDismissRequest = { confirmingRemoval = false },
            title = { Text("Remove \u201C${account.name}\u201D?") },
            text = { Text("Its downloads are deleted from this device. Your reading positions are kept on the library.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmingRemoval = false
                    scope.launch { app.forgetPerson(account.id); app.servers.remove(account.id); onDismiss() }
                }) { Text("Remove Library", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmingRemoval = false }) { Text("Cancel") } },
        )
    }
}

private sealed interface RatingsPhase {
    data object Loading : RatingsPhase
    data class Loaded(val ratings: Set<ContentRating>) : RatingsPhase
    data class Saving(val ratings: Set<ContentRating>) : RatingsPhase
    data class Failed(val error: ChekError) : RatingsPhase
}

/** The common choices, each a set of ratings; anything else is Custom. */
private enum class RatingPreset(val title: String, val ratings: Set<ContentRating>?) {
    Everyone("Everyone", setOf(ContentRating.Safe)),
    Teen("Teen", setOf(ContentRating.Safe, ContentRating.Suggestive)),
    Mature("Mature", ContentRating.entries.toSet()),
    Custom("Custom", null);

    companion object {
        fun of(ratings: Set<ContentRating>) = entries.firstOrNull { it.ratings == ratings } ?: Custom
    }
}

/**
 * Which series a library's search and sites show. The app only narrows
 * the choice: Mature is turned on in the web app after confirming your
 * age there, so it is never offered here.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContentRatingsSection(account: ServerAccount) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember(account.id) { mutableStateOf<RatingsPhase>(RatingsPhase.Loading) }
    var failure by remember { mutableStateOf<ChekError?>(null) }
    var openingWeb by remember { mutableStateOf(false) }
    val webReachable = account.baseUrl.startsWith("https://")

    suspend fun load() {
        val before = (phase as? RatingsPhase.Loaded)?.ratings
        if (before == null) phase = RatingsPhase.Loading
        try {
            phase = RatingsPhase.Loaded(app.servers.withSession(account.id) { it.contentRatings() })
        } catch (e: Exception) {
            if (before == null) phase = RatingsPhase.Failed(e.asChekError())
        }
    }

    // Again on coming back from the web app, to show what was chosen there.
    LifecycleResumeEffect(account.id) {
        val job = scope.launch { load() }
        onPauseOrDispose { job.cancel() }
    }

    SectionHeader("Content")
    SettingsGroup {
        when (val p = phase) {
            RatingsPhase.Loading -> SettingsRow("Show", trailing = { LoadingIndicator(Modifier.size(32.dp)) })
            is RatingsPhase.Failed -> SettingsRow("Show", trailing = {
                TextButton(onClick = { scope.launch { load() } }) { Text("Try Again") }
            })
            is RatingsPhase.Loaded, is RatingsPhase.Saving -> {
                val ratings = (p as? RatingsPhase.Loaded)?.ratings ?: (p as RatingsPhase.Saving).ratings
                val current = RatingPreset.of(ratings)
                val choices = buildList {
                    add(RatingPreset.Everyone)
                    add(RatingPreset.Teen)
                    // Mature and Custom are listed only while they're what the web app chose.
                    if (current == RatingPreset.Mature || current == RatingPreset.Custom) add(current)
                }
                val canChange = !account.isDemo && p is RatingsPhase.Loaded
                GroupTile {
                    ChoiceButtonGroup(
                        options = choices.map { it to it.title },
                        selected = current,
                        // Only Everyone and Teen can be chosen here; the others are shown, not offered.
                        enabled = { preset -> preset == current || (canChange && (preset == RatingPreset.Everyone || preset == RatingPreset.Teen)) },
                        onSelect = select@{ preset ->
                            if (!canChange) return@select
                            if (preset != RatingPreset.Everyone && preset != RatingPreset.Teen) return@select
                            val set = preset.ratings ?: return@select
                            phase = RatingsPhase.Saving(set)
                            failure = null
                            scope.launch {
                                phase = try {
                                    RatingsPhase.Loaded(app.servers.withSession(account.id) { it.setContentRatings(set) })
                                } catch (e: Exception) {
                                    // What the library still uses stays shown, with why.
                                    failure = e.asChekError()
                                    RatingsPhase.Loaded(ratings)
                                }
                            }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    SettingsRow(
        "Content Settings on the Web",
        icon = Icons.Outlined.Language,
        accent = true,
        enabled = webReachable && !openingWeb,
        onClick = {
            openingWeb = true
            failure = null
            scope.launch {
                val uri = Uri.parse("https://app.chek.page/settings/content").buildUpon()
                    .appendQueryParameter("server", account.baseUrl)
                try {
                    // A one-time code in the fragment, which browsers never send to a server.
                    val code = app.servers.withSession(account.id) { it.webLink() }
                    uri.encodedFragment("code=${Uri.encode(code)}")
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri.build()))
                } catch (e: ChekError.NotFound) {
                    // A server from before web links: the web app asks to sign in.
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri.build()))
                } catch (e: Exception) {
                    failure = e.asChekError()
                } finally {
                    openingWeb = false
                }
            }
        },
    )
    }
    val error = (phase as? RatingsPhase.Failed)?.error ?: failure
    SectionFooter(
        when {
            error != null -> listOfNotNull(error.title, error.recovery).joinToString(". ")
            account.isDemo -> "The sample library shows safe and suggestive series."
            (phase as? RatingsPhase.Loaded)?.ratings?.any { it.isMature } == true ->
                "Mature series are on, chosen on the web. Choose Everyone or Teen to turn them off. Applies to search and sites in this library, on all your devices."
            !webReachable -> "Applies to search and sites in this library, on all your devices. Mature series can be turned on from the web only when the server has an https address."
            else -> "Applies to search and sites in this library, on all your devices. Mature series, for adults only, can be turned on from the web."
        }
    )
}

/** Whether a shared library's sites update by themselves, and the updates waiting when they don't. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SiteUpdatesSection(account: ServerAccount) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val pending by app.siteUpdates.pending.collectAsStateWithLifecycle()
    val checking by app.siteUpdates.checking.collectAsStateWithLifecycle()
    var automatic by remember(account.id) { mutableStateOf(app.siteUpdates.isAutomatic(account.id)) }
    val waiting = pending[account.id] ?: 0
    LaunchedEffect(account.id) { app.siteUpdates.check(account.id, force = false) }

    SectionHeader("Sites")
    SettingsGroup {
    SettingsRow(
        "Update Sites Automatically",
        onClick = { automatic = !automatic; scope.launch { app.siteUpdates.setAutomatic(account.id, automatic) } },
        trailing = {
            SettingsSwitch(checked = automatic, onCheckedChange = { on -> automatic = on; scope.launch { app.siteUpdates.setAutomatic(account.id, on) } })
        },
    )
    when {
        account.id in checking -> SettingsRow("Checking for updates\u2026", trailing = {
            LoadingIndicator(Modifier.size(32.dp))
        })
        waiting > 0 -> SettingsRow(
            if (waiting == 1) "Update 1 Site" else "Update $waiting Sites",
            accent = true,
            onClick = { scope.launch { app.siteUpdates.updateAll(account.id) } },
        )
    }
    }
    SectionFooter(
        if (automatic) "Chek looks for new versions of this library's sites a few times a day and installs them."
        else "Chek looks for new versions of this library's sites a few times a day and shows how many are waiting on the Shared tab."
    )
}
