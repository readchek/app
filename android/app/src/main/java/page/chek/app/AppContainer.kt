package page.chek.app

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.Cache
import okhttp3.OkHttpClient
import page.chek.app.data.servers.LocalOnlyCleartext
import page.chek.app.data.servers.ServerStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The app's long-lived objects. Each feature keeps its own store here
 * through [single], declared beside the store as an extension property,
 * e.g. `val AppContainer.library get() = single { LibraryStore(it) }`.
 */
class AppContainer(val context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        // Before connecting, and again for each redirect.
        .addInterceptor(LocalOnlyCleartext)
        .addNetworkInterceptor(LocalOnlyCleartext)
        .cache(Cache(File(context.cacheDir, "http"), 256L * 1024 * 1024))
        .build()

    val servers = ServerStore(context, http)

    /**
     * Loads covers and pages. Requests carry each account's token, which
     * screens add with `ImageRequest.Builder.httpHeaders`.
     */
    val images: ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .crossfade(150)
        .build()

    @PublishedApi internal val singles = ConcurrentHashMap<String, Any>()

    /** One [T] for the app's lifetime, keyed by its class unless [key] is given. */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified T : Any> single(key: String = T::class.java.name, noinline create: (AppContainer) -> T): T =
        // Locked rather than getOrPut: the background worker and the main thread can ask for the
        // same store at once, and two copies would each own their own state. The lock is
        // reentrant, so a store that asks for another while being made is fine.
        (singles[key] ?: synchronized(singles) { singles[key] ?: create(this).also { singles[key] = it } }) as T
}

val LocalApp = staticCompositionLocalOf<AppContainer> { error("No AppContainer") }

/** Files handed to the app by other apps, waiting for the library to import them. */
val AppContainer.incomingFiles: kotlinx.coroutines.flow.MutableStateFlow<List<android.net.Uri>>
    get() = single("incomingFiles") { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) }
