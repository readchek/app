package page.chek.app.data.servers

import okhttp3.HttpUrl
import page.chek.app.data.api.ChekError
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Why a library couldn't be added, in the words the form shows. */
data class ConnectionFailure(val title: String, val message: String)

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
            "Chek only uses http:// for libraries on your own network. Use the library's https:// address.",
        )
        error is ChekError.InvalidResponse || error is ChekError.NotFound -> ConnectionFailure(
            "Not a Chek Library",
            "Something answered at this address, but it isn't a Chek library. Check the address and its port.",
        )
        error is ChekError.Server -> ConnectionFailure(
            "The Library Isn't Answering",
            "Its server had a problem (error ${error.status}). Try again in a few minutes.",
        )
        cause is SSLException -> if (local) ConnectionFailure(
            "Couldn't Connect Securely",
            "If the library's address starts with http://, type that too. Otherwise its certificate isn't one this device trusts.",
        ) else ConnectionFailure(
            "Couldn't Connect Securely",
            "This device doesn't trust the certificate at this address. Check the address, or ask whoever runs the library.",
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
