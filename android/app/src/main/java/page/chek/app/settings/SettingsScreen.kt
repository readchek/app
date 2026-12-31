package page.chek.app.settings

import androidx.compose.ui.semantics.heading
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Notifications
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import page.chek.app.sources.FollowNotifications
import androidx.compose.material.icons.outlined.TextFields
import page.chek.app.reader.readerSettings
import page.chek.app.reader.AppearanceSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import page.chek.app.shared.downloads
import androidx.compose.material.icons.outlined.VisibilityOff
import page.chek.app.reader.hiddenCommenters
import page.chek.app.shared.forgetPerson
import page.chek.app.shared.libraryOrder
import page.chek.app.shared.readableWidth
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import page.chek.app.LocalApp
import page.chek.app.data.api.asChekError
import page.chek.app.data.servers.DemoMode
import page.chek.app.data.servers.ServerAccount
import page.chek.app.library.library
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.ui.components.ChekTopBar
import page.chek.app.ui.theme.AppTheme
import page.chek.app.ui.theme.ColorMode
import java.io.File

/** App settings: appearance, shared libraries, storage and information about Chek. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val context = LocalContext.current
    val appearance by app.appearance.state.collectAsStateWithLifecycle()
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val order by app.libraryOrder.order.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selectedAccount by remember { mutableStateOf<String?>(null) }
    var sampleOpening by remember { mutableStateOf(false) }
    var showingHidden by remember { mutableStateOf(false) }
    var readingDefaults by remember { mutableStateOf<ReadingDefaults?>(null) }
    val version = remember { versionDescription(context) }
    val open: (String) -> Unit = { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { ChekTopBar("Settings", scroll) },
    ) { padding ->
        LazyColumn(Modifier.readableWidth().fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            section("Appearance")
            item {
                // Dynamic color arrived in Android 12; below it there's nothing to match.
                val canMatchPhone = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                val matching = canMatchPhone && appearance.phoneColors
                SettingsGroup {
                    if (canMatchPhone) {
                        SettingsRow(
                            title = "Match Phone Colors",
                            icon = Icons.Outlined.Palette,
                            supporting = "Use your wallpaper\u2019s colors instead of Chek\u2019s own.",
                            onClick = { app.appearance.update { it.copy(phoneColors = !it.phoneColors) } },
                            trailing = {
                                SettingsSwitch(
                                    checked = appearance.phoneColors,
                                    onCheckedChange = { on -> app.appearance.update { it.copy(phoneColors = on) } },
                                )
                            },
                        )
                    }
                    SettingsRow(
                        title = "Chibi Manga Look",
                        icon = Icons.Outlined.Pets,
                        supporting = "Chibi Manga\u2019s green, for readers who came from it.",
                        enabled = !matching,
                        onClick = { app.appearance.update { it.copy(theme = if (it.theme == AppTheme.ChibiManga) AppTheme.Chek else AppTheme.ChibiManga) } },
                        trailing = {
                            SettingsSwitch(
                                checked = appearance.theme == AppTheme.ChibiManga,
                                enabled = !matching,
                                onCheckedChange = { on -> app.appearance.update { it.copy(theme = if (on) AppTheme.ChibiManga else AppTheme.Chek) } },
                            )
                        },
                    )
                    GroupTile {
                        ChoiceButtonGroup(
                            options = listOf(ColorMode.System to "System", ColorMode.Light to "Light", ColorMode.Dark to "Dark"),
                            selected = appearance.colorMode,
                            onSelect = { mode -> app.appearance.update { it.copy(colorMode = mode) } },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }

            section("Reading")
            item {
                // What books and comics not opened yet start with; each one keeps its own after.
                SettingsGroup {
                    SettingsRow("Books", icon = Icons.Outlined.TextFields, onClick = { readingDefaults = ReadingDefaults.Books })
                    SettingsRow("Comics", icon = Icons.Outlined.AutoStories, onClick = { readingDefaults = ReadingDefaults.Comics })
                }
            }
            footer("Changes here apply to books and comics you haven't opened yet. Each one keeps the settings you choose while reading it.")

            section("Comments")
            item {
                val hidden by app.hiddenCommenters.all.collectAsStateWithLifecycle()
                val count = hidden.values.sumOf { it.size }
                SettingsGroup { SettingsRow(
                    "Hidden Commenters",
                    icon = Icons.Outlined.VisibilityOff,
                    onClick = { showingHidden = true },
                    // A count only when there's someone to count.
                    trailing = if (count > 0) ({ ValueText("$count") }) else null,
                ) }
            }
            footer("Comments come from each site and are read-only. To report one, use its menu to open it on its site.")

            followingSection()

            section("Shared Libraries")
            item {
                SettingsGroup {
                    app.libraryOrder.sorted(accounts, order).forEach { account ->
                        val signedIn = app.servers.isSignedIn(account.id)
                        SettingsRow(
                            title = account.name,
                            icon = Icons.Outlined.Dns,
                            supporting = if (signedIn) "${account.userName} \u00B7 ${hostOf(account)}" else "Signed out \u00B7 ${hostOf(account)}",
                            onClick = { selectedAccount = account.id },
                        )
                    }
                    SettingsRow("Add Shared Library", icon = Icons.Outlined.Add, accent = true, onClick = { router.push(Routes.AddServer) })
                }
            }

            section("Sample Library")
            val demo = accounts.firstOrNull { it.isDemo }
            item { SettingsGroup {
                if (demo != null) {
                    SettingsRow("Close Sample Library", icon = Icons.Outlined.Close, accent = true, onClick = { scope.launch { app.forgetPerson(demo.id); app.servers.remove(demo.id) } })
                } else {
                    SettingsRow(
                        "Try the Sample Library",
                        icon = Icons.Outlined.AutoAwesome,
                        accent = true,
                        trailing = if (sampleOpening) ({ LoadingIndicator(Modifier.size(32.dp)) }) else null,
                        enabled = !sampleOpening,
                        onClick = {
                            sampleOpening = true
                            scope.launch {
                                try {
                                    val account = app.servers.addDemo()
                                    router.push(Routes.Server(account.id))
                                } catch (e: Exception) {
                                    router.openingFailure = "Couldn't Open the Sample Library" to e.asChekError().recovery
                                } finally {
                                    sampleOpening = false
                                }
                            }
                        },
                    )
                }
            } }
            footer(
                if (demo != null) "The sample library stays until you close it."
                else "Browse free books and comics to see what Chek can do."
            )

            storageSection()

            section("About")
            item { SettingsGroup {
                SettingsRow("Version", icon = Icons.Outlined.Info, trailing = { ValueText(version) })
                SettingsRow("chek.page", icon = Icons.Outlined.Language, onClick = { open("https://chek.page") })
                SettingsRow("Report a Problem", icon = Icons.Outlined.BugReport, onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, ProblemReport.url(version)))
                })
                SettingsRow("Privacy Policy", icon = Icons.Outlined.Lock, onClick = { open("https://chek.page/privacy") })
            } }
            footer("Chek replaces Chibi Manga. To report a problem by email instead, write to support@chek.page.")
        }
    }

    if (showingHidden) HiddenCommentersSheet(onDismiss = { showingHidden = false })
    readingDefaults?.let { kind ->
        val all by app.readerSettings.all.collectAsStateWithLifecycle()
        AppearanceSheet(
            title = "Reading",
            settings = all[DEFAULTS_KEY] ?: app.readerSettings.settings(DEFAULTS_KEY),
            isBook = kind == ReadingDefaults.Books,
            onChange = { change -> app.readerSettings.update(DEFAULTS_KEY, change) },
            onDismiss = { readingDefaults = null },
        )
    }
    selectedAccount?.let { id ->
        val account = accounts.firstOrNull { it.id == id }
        if (account == null) selectedAccount = null
        else AccountSheet(account, onDismiss = { selectedAccount = null })
    }
}

private enum class ReadingDefaults { Books, Comics }

/** The reader store's key for what publications not opened yet start with. */
private const val DEFAULTS_KEY = "_defaults"

private fun hostOf(account: ServerAccount): String = Uri.parse(account.baseUrl).host ?: account.baseUrl

/** The newer call that takes `PackageInfoFlags` needs Android 13, and the app runs on Android 9. */
@Suppress("DEPRECATION")
private fun versionDescription(context: android.content.Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    "${info.versionName} (${info.longVersionCode})"
}.getOrDefault("?")

/** What the app keeps on the device, and a way to clear what can be fetched again. */
private data class StorageSizes(val library: Long, val downloads: Long, val cache: Long) {
    val total: Long get() = library + downloads + cache
}

private fun LazyListScope.storageSection() {
    section("Storage")
    item {
        val app = LocalApp.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var sizes by remember { mutableStateOf<StorageSizes?>(null) }
        var clearing by remember { mutableStateOf(false) }
        var confirmingRemoval by remember { mutableStateOf(false) }
        val cacheDir = context.cacheDir
        suspend fun measure() = StorageSizes(app.library.size(), app.downloads.size(), folderSize(cacheDir))
        LaunchedEffect(Unit) { sizes = measure() }
        val format: (Long?) -> String = { it?.let { b -> Formatter.formatShortFileSize(context, b) } ?: "\u2026" }
        val current = sizes
        SettingsGroup { if (current != null && current.total == 0L) {
            // One line rather than three zeros over dead buttons.
            SettingsRow("Nothing stored yet.", icon = Icons.Outlined.Storage, enabled = false)
        } else {
            SettingsRow("Library", icon = Icons.Outlined.Storage, trailing = { ValueText(format(current?.library)) })
            SettingsRow("Downloads", icon = Icons.Outlined.Download, trailing = { ValueText(format(current?.downloads)) })
            SettingsRow("Recently Read and Covers", icon = Icons.Outlined.History, trailing = { ValueText(format(current?.cache)) })
            // Each action only while it has something to act on.
            if ((current?.cache ?: 0) > 0) {
                SettingsRow("Free Up Space", icon = Icons.Outlined.CleaningServices, accent = true, enabled = !clearing, onClick = {
                    clearing = true
                    scope.launch {
                        withContext(Dispatchers.IO) { cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
                        app.images.memoryCache?.clear()
                        sizes = measure()
                        clearing = false
                    }
                })
            }
            if ((current?.downloads ?: 0) > 0) {
                SettingsRow("Remove All Downloads", icon = Icons.Outlined.DeleteOutline, destructive = true, onClick = { confirmingRemoval = true })
            }
        } }
        if (confirmingRemoval) {
            AlertDialog(
                onDismissRequest = { confirmingRemoval = false },
                title = { Text("Remove All Downloads?") },
                text = { Text("You can download them again any time.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmingRemoval = false
                        scope.launch {
                            app.downloads.removeEverything()
                            sizes = measure()
                        }
                    }) { Text("Remove Downloads", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { confirmingRemoval = false }) { Text("Cancel") } },
            )
        }
    }
    footer("Freeing up space clears copies of recently read books from shared libraries and cover images. They're fetched again as you read. Your library, downloads, and reading positions are kept.")
}

private suspend fun folderSize(folder: File): Long = withContext(Dispatchers.IO) {
    folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

internal fun LazyListScope.section(title: String) {
    item { SectionHeader(title) }
}

internal fun LazyListScope.footer(text: String) {
    item { SectionFooter(text) }
}

@Composable
internal fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
internal fun SectionFooter(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** One row of a settings list: a quiet `ListItem`, tappable when it does something. */
@Composable
internal fun SettingsRow(
    title: String,
    icon: ImageVector? = null,
    supporting: String? = null,
    accent: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        destructive -> MaterialTheme.colorScheme.error
        accent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    ListItem(
        headlineContent = { Text(title, color = color) },
        supportingContent = supporting?.let { { Text(it, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = if (accent || destructive || !enabled) color else MaterialTheme.colorScheme.onSurfaceVariant) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.clip(GroupRowShape).then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier),
    )
}

/** A tile in a [SettingsGroup] for content that isn't a row, such as a button group. */
@Composable
internal fun GroupTile(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().clip(GroupRowShape).background(MaterialTheme.colorScheme.surfaceContainer),
    ) { content() }
}

/**
 * Whether new chapters in followed series are announced, which Android
 * decides, with the way to change it, as iOS's Following section does.
 */
private fun LazyListScope.followingSection() {
    section("Following")
    item {
        val context = LocalContext.current
        val activity = context as? android.app.Activity
        fun allowed() = !FollowNotifications.needsPermission(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()
        var on by remember { mutableStateOf(allowed()) }
        // Back from the system's settings, where it may have changed.
        LifecycleResumeEffect(Unit) {
            on = allowed()
            onPauseOrDispose { }
        }
        val openSystemSettings = {
            // Some trimmed-down builds of Android leave the screen out; then the app's details page has the switch.
            runCatching {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }.recoverCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }
            Unit
        }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            on = allowed()
            // Refused for good, so Android shows no prompt any more: its settings are the only way on.
            if (!granted && activity != null && Build.VERSION.SDK_INT >= 33 &&
                !activity.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)
            ) openSystemSettings()
        }
        // One switch, as Android apps have it: on asks for the permission,
        // and off (which only Android can do) opens its settings.
        val toggle = {
            if (!on && FollowNotifications.needsPermission(context)) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else openSystemSettings()
        }
        SettingsGroup {
            SettingsRow(
                "New Chapter Notifications",
                icon = if (on) Icons.Outlined.NotificationsActive else Icons.Outlined.Notifications,
                onClick = toggle,
                trailing = { SettingsSwitch(checked = on, onCheckedChange = { toggle() }) },
            )
        }
    }
    footer("Chek checks for new chapters in series you follow a few times a day and notifies you.")
}

/** A value shown at the end of a row, such as a size or a version, in body type rather than ListItem's small label. */
@Composable
internal fun ValueText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A settings switch that answers with a light tap, as Android's own Settings switches do. */
@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val haptics = LocalHapticFeedback.current
    Switch(
        checked = checked,
        enabled = enabled,
        onCheckedChange = { on ->
            haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onCheckedChange(on)
        },
    )
}
