package page.chek.app.data.api

import page.chek.app.data.servers.InsecureAddressException
import page.chek.app.data.servers.isLocalNetwork
import kotlinx.serialization.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

val ChekJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
    coerceInputValues = true
}

/**
 * Talks to one Chek server as one person, with a bearer token, never
 * cookies. Feature areas add their calls as extension functions in
 * `ChekClient+<Area>.kt` files, using [get], [send] and [url].
 */
class ChekClient(
    val baseUrl: HttpUrl,
    val token: String?,
    val http: OkHttpClient,
) {
    /** A URL on this server, e.g. `url("api/v1/me")`. */
    fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val builder = baseUrl.newBuilder()
        path.trim('/').split('/').forEach { builder.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) builder.addQueryParameter(k, v) }
        return builder.build()
    }

    /** Whether [url] is on this server, the only place its token may go. */
    fun owns(url: HttpUrl): Boolean = url.scheme == baseUrl.scheme && url.host == baseUrl.host && url.port == baseUrl.port

    /** [owns] for a URL as text; anything that doesn't parse isn't this server's. */
    fun owns(url: String): Boolean = url.toHttpUrlOrNull()?.let(::owns) == true

    /** A request with this account's token, for images and files too. The token is never sent to another host. */
    fun request(url: HttpUrl): Request.Builder = Request.Builder().url(url).apply {
        if (token != null && owns(url)) header("Authorization", "Bearer $token")
    }

    suspend inline fun <reified T> get(path: String, query: Map<String, String?> = emptyMap()): T =
        send(request(url(path, query)).get().build(), serializer())

    suspend inline fun <reified T> getPage(path: String, cursor: String?, limit: Int = 60, query: Map<String, String?> = emptyMap()): ChekApi.Page<T> =
        get(path, query + mapOf("cursor" to cursor, "limit" to limit.toString()))

    suspend inline fun <reified B, reified T> post(path: String, body: B): T =
        send(request(url(path)).post(jsonBody(body)).build(), serializer())

    suspend inline fun <reified B, reified T> put(path: String, body: B): T =
        send(request(url(path)).put(jsonBody(body)).build(), serializer())

    suspend inline fun <reified B, reified T> patch(path: String, body: B): T =
        send(request(url(path)).patch(jsonBody(body)).build(), serializer())

    /** A call whose answer has no body worth reading. */
    suspend fun sendEmpty(request: Request) {
        execute(request).use { check(it) }
    }

    suspend fun delete(path: String) = sendEmpty(request(url(path)).delete().build())

    inline fun <reified B> jsonBody(body: B): RequestBody =
        ChekJson.encodeToString(serializer<B>(), body).toRequestBody(JSON)

    suspend fun <T> send(request: Request, serializer: KSerializer<T>): T {
        val response = execute(request)
        return response.use {
            check(it)
            val text = withContext(Dispatchers.IO) { it.body.string() }
            try {
                ChekJson.decodeFromString(serializer, text)
            } catch (e: Exception) {
                throw ChekError.InvalidResponse
            }
        }
    }

    suspend fun execute(request: Request): Response = try {
        http.newCall(request).await()
    } catch (e: IOException) {
        throw ChekError.Offline(e)
    }

    /** Turns an error status into a [ChekError]. */
    fun check(response: Response) {
        if (response.isSuccessful) return
        val body = runCatching { response.peekBody(64 * 1024).string() }.getOrNull()
        val error = body?.let { runCatching { ChekJson.decodeFromString<ChekApi.ErrorBody>(it) }.getOrNull() }
        throw when (response.code) {
            401 -> ChekError.Unauthorized
            404 -> ChekError.NotFound
            409 -> body?.let { runCatching { ChekJson.decodeFromString<ChekApi.ProgressConflict>(it) }.getOrNull() }
                ?.let { ChekError.ProgressConflict(it.current) }
                ?: ChekError.Server(409, error?.code)
            else -> ChekError.Server(response.code, error?.code)
        }
    }

    // Core calls every area uses.

    @Serializable
    private data class Health(val status: String = "")

    /**
     * Checks that a Chek server answers here, and not something else. Returns
     * the address it answered at, which a redirect from http:// to https://
     * makes different: signing in there directly keeps the redirect from
     * turning the request into another kind. An `https://` address that
     * leads to `http://` is refused, since a password would follow it there.
     */
    suspend fun checkHealth(): HttpUrl = execute(Request.Builder().url(url("health")).build()).use { response ->
        check(response)
        val text = withContext(Dispatchers.IO) { runCatching { response.peekBody(64 * 1024).string() }.getOrDefault("") }
        val health = runCatching { ChekJson.decodeFromString<Health>(text) }.getOrNull()
        if (health?.status != "ok") throw ChekError.InvalidResponse
        val answered = response.request.url
        if (baseUrl.isHttps && !answered.isHttps) throw ChekError.Offline(InsecureAddressException(answered.host))
        if (answered.pathSegments.last() != "health") baseUrl
        else answered.newBuilder().setPathSegment(answered.pathSize - 1, "").query(null).build()
    }

    @Serializable
    private data class ServerInfo(val setupRequired: Boolean = false)

    /** Whether nobody has made the first account yet. Older servers can't say. */
    suspend fun needsSetup(): Boolean = try {
        get<ServerInfo>("api/v1/server").setupRequired
    } catch (e: ChekError) {
        false
    }

    suspend fun me(): ChekApi.User = get("api/v1/me")

    suspend fun libraries(): List<ChekApi.Library> = get<ChekApi.Items<ChekApi.Library>>("api/v1/libraries").items

    fun coverUrl(publication: Long): HttpUrl = url("api/v1/publications/$publication/cover")
    fun fileUrl(publication: Long): HttpUrl = url("api/v1/publications/$publication/file")
    fun pageUrl(publication: Long, index: Int): HttpUrl = url("api/v1/publications/$publication/pages/$index")

    companion object {
        val JSON = "application/json".toMediaType()

        /**
         * The addresses to try for what someone typed, best first; none when
         * it isn't an address. Without a scheme it's HTTPS, except on this
         * device or the local network, where servers usually run without TLS:
         * there HTTP comes first and HTTPS second.
         */
        fun parseAddress(text: String): List<HttpUrl> {
            val trimmed = text.trim()
            if ("://" in trimmed) return listOfNotNull(trimmed.toHttpUrlOrNull()?.let(::serverRoot))
            val secure = "https://$trimmed".toHttpUrlOrNull() ?: return emptyList()
            if (!isLocalNetwork(secure.host)) return listOf(serverRoot(secure))
            return listOfNotNull("http://$trimmed".toHttpUrlOrNull(), secure).map(::serverRoot)
        }

        /** The server's own address, from any address on it. */
        private fun serverRoot(typed: HttpUrl): HttpUrl {
            // The address is often copied from the browser, where it leads
            // to a page of the server's rather than to the server.
            val path = typed.pathSegments.filter { it.isNotEmpty() }.takeWhile { it != "admin" }
            return typed.newBuilder().encodedPath("/").query(null).fragment(null).apply {
                path.forEach { addPathSegment(it) }
                if (path.isNotEmpty()) addPathSegment("")
            }.build()
        }
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
    })
    cont.invokeOnCancellation { cancel() }
}
