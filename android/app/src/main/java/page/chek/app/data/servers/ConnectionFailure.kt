package page.chek.app.data.servers

import okhttp3.HttpUrl
import page.chek.app.data.api.ChekError
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/** Why a library couldn't be added, in the words the form shows. */
data class ConnectionFailure(val title: String, val message: String)

/** No library answered, and [failure] says why. */
class NoLibraryException(val failure: ConnectionFailure) : Exception(failure.title)

/**
 * The first of [addresses] a library answers at, as [check] finds it. An
 * address copied from a browser is often a page of the library's, so when
 * something else answers there, the addresses above it are tried too.
 */
suspend fun findLibrary(addresses: List<HttpUrl>, check: suspend (HttpUrl) -> HttpUrl): HttpUrl {
    var failure: ConnectionFailure? = null
    var refusedCertificate: ConnectionFailure? = null
    for (address in addresses) {
        var candidate: HttpUrl? = address
        while (candidate != null) {
            val trying = candidate
            candidate = try {
                return check(trying)
            } catch (e: ChekError) {
                if (failure == null) failure = connectionFailure(trying, e)
                // Says more than whatever http:// at the same address did.
                if (refusedCertificate == null && e.isCertificate) refusedCertificate = connectionFailure(trying, e)
                if (e is ChekError.Offline) null else trying.parent
            }
        }
    }
    throw NoLibraryException(
        refusedCertificate ?: failure
            ?: ConnectionFailure("Check the Address", "Enter the address you were given, such as books.example.com."),
    )
}

/** The address one step up, or null at the top. */
private val HttpUrl.parent: HttpUrl?
    get() {
        val path = pathSegments.filter { it.isNotEmpty() }
        if (path.isEmpty()) return null
        return newBuilder().encodedPath("/").apply {
            path.dropLast(1).forEach { addPathSegment(it) }
            if (path.size > 1) addPathSegment("")
        }.build()
    }

private val Throwable.isCertificate: Boolean
    get() = generateSequence(this) { it.cause ?: (it as? ChekError.Offline)?.reason }
        .take(8).any { it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException }

/**
 * What to say when nothing useful answered at [address]. Each cause has its
 * own fix, so "check the address" alone would leave people guessing.
 */
fun connectionFailure(address: HttpUrl, error: Throwable): ConnectionFailure {
    val cause = (error as? ChekError.Offline)?.reason ?: error
    val local = isLocalNetwork(address.host)
    return when {
        cause is InsecureAddressException -> ConnectionFailure(
            "This Address Isn't Secure",
            if (address.isHttps) "It leads to an http:// address, which isn't encrypted. Ask whoever runs the library for the right one."
            else "Chek only uses http:// for libraries on your own network. Use the library's https:// address, or its IP address if it's at home.",
        )
        // A page behind another sign-in, or one that refuses everyone, isn't a library either.
        error is ChekError.InvalidResponse || error is ChekError.NotFound || error is ChekError.Unauthorized ||
            error is ChekError.Server && error.status in 300..499 -> ConnectionFailure(
            "Not a Chek Library",
            "Something answered at this address, but it isn't a Chek library. Check the address and its port.",
        )
        error is ChekError.Server -> ConnectionFailure(
            "The Library Isn't Answering",
            "Its server had a problem (error ${error.status}). Try again in a few minutes.",
        )
        error.isCertificate -> ConnectionFailure(
            "Couldn't Connect Securely",
            "This device doesn't trust the certificate at this address. Check the address, or ask whoever runs the library.",
        )
        cause is SSLException -> if (local) ConnectionFailure(
            "Couldn't Connect Securely",
            "If the library's address starts with http://, type that too.",
        ) else ConnectionFailure(
            "Couldn't Connect Securely",
            "Something answered at this address, but not over https://. Check the address and its port. If the library is at home, use its IP address.",
        )
        cause is UnknownHostException -> ConnectionFailure(
            "Couldn't Find This Address",
            if (local) "Check the spelling, and that this device is on the same network as the library."
            else "Check the spelling and your internet connection.",
        )
        local && (cause is ConnectException || cause is SocketTimeoutException || cause is NoRouteToHostException) -> ConnectionFailure(
            "The Library Didn't Answer",
            if (address.port == HttpUrl.defaultPort(address.scheme))
                "Check that this device is on the same network. The address may need a port too, such as ${address.host}:8080."
            else "Check that this device is on the same network, that the library is running, and that ${address.port} is its port.",
        )
        else -> ConnectionFailure("Couldn't Connect", "Check the address and your internet connection.")
    }
}
