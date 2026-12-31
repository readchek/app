package page.chek.app.data.servers

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress

/** Domains that only ever name something on a home or office network. */
private val localDomains = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".localdomain", ".localhost", ".intranet", ".fritz.box")

/**
 * Whether [host] names this device or something on a private network,
 * where libraries usually run without TLS. Judged from the whole host, so
 * `localhost.example.com` doesn't count.
 */
fun isLocalNetwork(host: String): Boolean {
    val name = host.lowercase().removeSurrounding("[", "]").trimEnd('.')
    if (name.isEmpty()) return false
    // IPv6: loopback, unique local (fc00::/7) and link-local (fe80::/10).
    if (':' in name) return name == "::1" || Regex("^(f[cd][0-9a-f]{2}|fe[89ab][0-9a-f]):").containsMatchIn(name)
    val parts = name.split('.')
    // A name with no dots, such as "nas", is one the home network gave it.
    if (parts.size == 1) return name.any { !it.isDigit() }
    if (localDomains.any { name.endsWith(it) }) return true
    val numbers = parts.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
    if (numbers.size != 4) return false
    val (a, b) = numbers
    return when (a) {
        10, 127 -> true
        172 -> b in 16..31
        192 -> b == 168
        169 -> b == 254
        // Shared address space, which Tailscale gives its devices.
        100 -> b in 64..127
        else -> false
    }
}

/** An `http://` address outside the local network, which Chek never sends anything to. */
class InsecureAddressException(host: String) : IOException("Not connecting to $host without encryption")

/**
 * Keeps unencrypted requests on the local network. Android's own switch for
 * them is all or nothing for addresses typed by hand, so the manifest allows
 * them and this refuses the rest, redirects included.
 */
object LocalOnlyCleartext : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps && !isLocalNetwork(url.host)) throw InsecureAddressException(url.host)
        return chain.proceed(chain.request())
    }
}

/**
 * From Android 17, apps need a permission to reach anything on the local
 * network. Without it connections there only time out.
 */
object LocalNetworkPermission {
    const val NAME = Manifest.permission.ACCESS_LOCAL_NETWORK

    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(NAME) == PackageManager.PERMISSION_GRANTED

    /** Whether reaching [host] needs the permission and it hasn't been given. */
    suspend fun isMissing(context: Context, host: String): Boolean {
        if (isGranted(context)) return false
        // A public name can lead home too, as "books.example.com" does when
        // the router answers for it.
        return isLocalNetwork(host) || withContext(Dispatchers.IO) {
            runCatching { InetAddress.getAllByName(host).any(::isPrivate) }.getOrDefault(false)
        }
    }

    private fun isPrivate(address: InetAddress): Boolean =
        address.isSiteLocalAddress || address.isLinkLocalAddress ||
            address.hostAddress?.let { isLocalNetwork(if (address is Inet6Address) it.substringBefore('%') else it) } == true
}
