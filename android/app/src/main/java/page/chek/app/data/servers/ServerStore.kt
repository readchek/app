package page.chek.app.data.servers

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.ChekError
import java.io.File
import java.util.UUID

/** A Chek server someone signed in to. */
@Serializable
data class ServerAccount(
    val id: String,
    val name: String,
    val baseUrl: String,
    val userName: String,
    val userId: Long? = null,
    val isAdmin: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    /**
     * Whether a session is kept for it. Not stored: it follows the token
     * file, and it's part of the value so screens hear signing in and out.
     */
    @kotlinx.serialization.Transient val hasSession: Boolean = false,
) {
    val isDemo: Boolean get() = id == DemoMode.ACCOUNT_ID
}

/** The sample library, answered by demo.chek.page with no real server. */
object DemoMode {
    const val ACCOUNT_ID = "d3a0c4e1-5e0b-4c6f-9b7e-0c5a1f2d9e01"
    const val BASE_URL = "https://demo.chek.page/"
    const val NAME = "Sample Library"
    const val USER = "demo"
    const val PASSWORD = "demochekreader"
}

@Serializable
private data class StoredServers(val version: Int = 1, val accounts: List<ServerAccount> = emptyList())

/**
 * Owns the list of servers and their sessions. Tokens are kept in the
 * app's private files, which no other app can read.
 */
class ServerStore(context: Context, private val http: OkHttpClient) {
    private val file = File(context.filesDir, "servers.json")
    private val tokenDir = File(context.filesDir, "sessions").apply { mkdirs() }
    // Tokens are read on every client(), often on the main thread, so they're kept in memory too.
    private val tokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val _accounts = MutableStateFlow(withSessions(load()))
    val accounts: StateFlow<List<ServerAccount>> = _accounts.asStateFlow()

    fun account(id: String): ServerAccount? = _accounts.value.firstOrNull { it.id == id }

    fun token(id: String): String? = tokens[id] ?: runCatching { File(tokenDir, id).takeIf { it.exists() }?.readText() }
        .getOrNull()?.takeIf { it.isNotEmpty() }?.also { tokens[id] = it }

    private fun withSessions(accounts: List<ServerAccount>) = accounts.map { it.copy(hasSession = token(it.id) != null) }

    // StateFlow drops a value equal to the last, so a sign-out has to change the list itself.
    private fun refreshSessions() {
        synchronized(this) { _accounts.value = withSessions(_accounts.value) }
    }

    /** A client for an account, signed in or not. */
    fun client(id: String): ChekClient? {
        val account = account(id) ?: return null
        return ChekClient(account.baseUrl.toHttpUrl(), token(id), http)
    }

    /** A client for a server that hasn't been added yet. */
    fun anonymousClient(baseUrl: String) = ChekClient(baseUrl.toHttpUrl(), null, http)

    /** Signs in and adds or updates the account. */
    suspend fun signIn(baseUrl: String, name: String?, user: String, password: String, existingId: String? = null): ServerAccount {
        // A redirect here could carry the password to another host.
        val client = ChekClient(baseUrl.toHttpUrl(), null, http.newBuilder().followRedirects(false).build())
        @Serializable
        data class SignIn(val name: String, val password: String)
        val session: ChekApi.Session = client.post("api/v1/auth/sign-in", SignIn(user, password))
        val id = existingId ?: if (baseUrl.trimEnd('/') == DemoMode.BASE_URL.trimEnd('/')) DemoMode.ACCOUNT_ID else UUID.randomUUID().toString()
        val existing = account(id)
        val account = ServerAccount(
            id = id,
            name = name ?: existing?.name ?: client.baseUrl.host,
            baseUrl = client.baseUrl.toString(),
            userName = session.user.name,
            userId = session.user.id,
            isAdmin = session.user.isAdmin,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
        )
        withContext(Dispatchers.IO) { page.chek.app.data.StoreFiles.write(File(tokenDir, id), session.token) }
        tokens[id] = session.token
        save(_accounts.value.filterNot { it.id == id } + account)
        return account
    }

    suspend fun addDemo(): ServerAccount = signIn(DemoMode.BASE_URL, DemoMode.NAME, DemoMode.USER, DemoMode.PASSWORD)

    /** Forgets the session but keeps the server, so signing in again is one step. */
    suspend fun signOut(id: String) {
        client(id)?.let { c ->
            runCatching { c.sendEmpty(c.request(c.url("api/v1/auth/sign-out")).post(ByteArray(0).toRequestBody()).build()) }
        }
        tokens.remove(id)
        withContext(Dispatchers.IO) { File(tokenDir, id).delete() }
        refreshSessions()
    }

    suspend fun remove(id: String) {
        signOut(id)
        save(_accounts.value.filterNot { it.id == id })
    }

    fun rename(id: String, name: String) {
        save(_accounts.value.map { if (it.id == id) it.copy(name = name) else it })
    }

    fun isSignedIn(id: String) = token(id) != null

    /**
     * Call when a server answers 401, so screens offer to sign in. Only the
     * session that was refused is forgotten: a late 401 for an old token
     * mustn't sign out the session made since.
     */
    fun sessionExpired(id: String, refusedToken: String? = null) {
        synchronized(this) {
            val current = token(id) ?: return
            if (refusedToken != null && refusedToken != current) return
            tokens.remove(id)
            File(tokenDir, id).delete()
        }
        refreshSessions()
    }

    private fun load(): List<ServerAccount> = runCatching {
        ChekJson.decodeFromString<StoredServers>(file.readText()).accounts
    }.getOrDefault(emptyList())

    private fun save(accounts: List<ServerAccount>) {
        synchronized(this) {
            _accounts.value = withSessions(accounts)
            page.chek.app.data.StoreFiles.write(file, ChekJson.encodeToString(StoredServers.serializer(), StoredServers(accounts = accounts)))
        }
    }
}

/** Runs [block], marking the session expired if the server says so. */
suspend fun <T> ServerStore.withSession(id: String, block: suspend (ChekClient) -> T): T {
    val client = client(id) ?: throw ChekError.NotFound
    return try {
        block(client)
    } catch (e: ChekError.Unauthorized) {
        sessionExpired(id, client.token)
        throw e
    }
}
