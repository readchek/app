package page.chek.app.sources

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import page.chek.app.AppContainer
import page.chek.app.data.api.InstalledExtension
import page.chek.app.data.api.extensionRepositories
import page.chek.app.data.api.installExtension
import page.chek.app.data.api.installedExtensions
import page.chek.app.data.api.refreshRepository
import page.chek.app.data.servers.DemoMode
import page.chek.app.data.servers.ServerStore
import page.chek.app.data.servers.withSession

/**
 * Keeps the sites added to each library current without anyone having to
 * look: whenever Sites opens, and at most every six hours when the app
 * does, it has the server read its repositories again and installs new
 * versions when automatic updates are on for that library, as they are
 * unless turned off.
 */
class SiteUpdates(context: Context, private val servers: ServerStore, private val formats: SourceFormats) {
    private val prefs = context.getSharedPreferences("sites.autoUpdate", Context.MODE_PRIVATE)
    private val _pending = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Sites with a newer version waiting, by account, for libraries that don't update by themselves. */
    val pending: StateFlow<Map<String, Int>> = _pending.asStateFlow()
    private val _checking = MutableStateFlow<Set<String>>(emptySet())
    val checking: StateFlow<Set<String>> = _checking.asStateFlow()
    private val lastCheck = mutableMapOf<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun isAutomatic(account: String): Boolean = prefs.getBoolean(account, true)

    suspend fun setAutomatic(account: String, isOn: Boolean) {
        prefs.edit().putBoolean(account, isOn).apply()
        if (isOn) check(account, force = true)
    }

    /**
     * Checks every signed-in library that hasn't been checked lately. It
     * goes on when the screen that asked is gone, since one cut short
     * wouldn't be tried again for hours.
     */
    fun startCheckingAll() {
        scope.launch {
            servers.accounts.value.filter { servers.isSignedIn(it.id) }.forEach { check(it.id, force = false) }
        }
    }

    suspend fun check(account: String, force: Boolean) {
        if (account in _checking.value) return
        val now = System.currentTimeMillis()
        if (!force && now - (lastCheck[account] ?: 0) < 6 * 60 * 60 * 1000) return
        lastCheck[account] = now
        // The sample library can't change its sites, so it's only asked what they are.
        if (account == DemoMode.ACCOUNT_ID) {
            runCatching { servers.withSession(account) { it.installedExtensions() } }.getOrNull()?.let { formats.remember(it, account) }
            return
        }
        _checking.value += account
        try {
            val repositories = runCatching { servers.withSession(account) { it.extensionRepositories() } }.getOrNull() ?: return
            // One that can't be read keeps its last index.
            repositories.forEach { repo -> runCatching { servers.withSession(account) { it.refreshRepository(repo.id) } } }
            val installed = runCatching { servers.withSession(account) { it.installedExtensions() } }.getOrNull() ?: return
            formats.remember(installed, account)
            val outdated = installed.filter { it.update != null && it.usable }
            _pending.value += account to if (isAutomatic(account)) installAll(account, outdated) else outdated.size
        } finally {
            _checking.value -= account
        }
    }

    /** Installs every waiting update for [account] now. */
    suspend fun updateAll(account: String) {
        val installed = runCatching { servers.withSession(account) { it.installedExtensions() } }.getOrNull() ?: return
        _checking.value += account
        try {
            _pending.value += account to installAll(account, installed.filter { it.update != null && it.usable })
        } finally {
            _checking.value -= account
        }
    }

    /** Notes what Sites just showed, so the count elsewhere agrees with it. */
    fun noteInstalled(installed: List<InstalledExtension>, account: String) {
        formats.remember(installed, account)
        _pending.value += account to if (isAutomatic(account)) 0 else installed.count { it.update != null && it.usable }
    }

    private suspend fun installAll(account: String, sites: List<InstalledExtension>): Int = sites.count { site ->
        runCatching { servers.withSession(account) { it.installExtension(site.id, site.repositoryId) } }.isFailure
    }
}

val AppContainer.siteUpdates: SiteUpdates get() = single { SiteUpdates(it.context, it.servers, it.sourceFormats) }
