package page.chek.app

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import page.chek.app.data.api.ChekClient
import page.chek.app.data.api.ChekError
import page.chek.app.data.servers.InsecureAddressException
import page.chek.app.data.servers.LocalOnlyCleartext
import page.chek.app.data.servers.NoLibraryException
import page.chek.app.data.servers.connectionFailure
import page.chek.app.data.servers.findLibrary
import page.chek.app.data.servers.isLocalNetwork
import page.chek.app.library.ImportFailure
import page.chek.app.library.failureSummary
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlin.concurrent.thread

/** What people type for a library, where it leads, and what they're told when it leads nowhere. */
class FirstRunTest {
    private fun addresses(text: String) = ChekClient.parseAddress(text).map { it.toString() }

    @Test fun publicHostsGetHttpsOnly() {
        assertEquals(listOf("https://books.example.com/"), addresses(" books.example.com\n"))
        assertEquals(listOf("https://localhost.example.com/"), addresses("localhost.example.com"))
        assertEquals(listOf("https://172.32.0.1/"), addresses("172.32.0.1"))
    }

    @Test fun homeServersGetHttpFirst() {
        assertEquals(listOf("http://192.168.1.20:8080/", "https://192.168.1.20:8080/"), addresses("192.168.1.20:8080"))
        assertEquals("http://nas:8080/", addresses("nas:8080").first())
        assertEquals("http://chek.local/", addresses("chek.local").first())
        assertEquals("http://100.101.1.2:8080/", addresses("100.101.1.2:8080").first())
    }

    @Test fun aTypedSchemeIsKept() {
        assertEquals(listOf("https://192.168.1.20/"), addresses("https://192.168.1.20"))
        assertEquals(listOf("http://books.example.com/"), addresses("http://books.example.com"))
    }

    @Test fun addressesCopiedFromTheBrowserLeadToTheServer() {
        assertEquals("http://192.168.1.20:8080/", addresses("http://192.168.1.20:8080/admin/people?x=1#top").first())
        assertEquals(listOf("https://example.com/chek/"), addresses("https://example.com/chek/?x=1"))
        assertEquals(listOf("https://example.com/chek/"), addresses("https://example.com/chek/admin"))
    }

    @Test fun nonsenseIsNoAddress() {
        for (text in listOf("", "   ", "not a server", "ftp://example.com", "http://")) assertEquals(text, emptyList<String>(), addresses(text))
    }

    @Test fun localNetworkIsJudgedFromTheWholeHost() {
        for (host in listOf("localhost", "nas", "chek.local", "chek.lan", "10.0.0.2", "172.16.0.1", "172.31.255.1", "192.168.0.9", "::1", "fd12:3456::1", "fe80::1", "127.0.0.1"))
            assertTrue(host, isLocalNetwork(host))
        for (host in listOf("", "8.8.8.8", "172.15.0.1", "192.169.0.1", "100.128.0.1", "10.0.0.2.example.com", "local.example.com", "2001:db8::1", "fdic.gov", "1234"))
            assertFalse(host, isLocalNetwork(host))
    }

    @Test fun unencryptedRequestsStayOnTheLocalNetwork() {
        val http = OkHttpClient.Builder().addInterceptor(LocalOnlyCleartext).addNetworkInterceptor(LocalOnlyCleartext)
            // Every name answers here, so only the interceptor can stop a request.
            .dns { listOf(InetAddress.getLoopbackAddress()) }.build()
        assertThrows(InsecureAddressException::class.java) {
            http.newCall(Request.Builder().url("http://books.example.com/").build()).execute()
        }
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                while (true) runCatching {
                    server.accept().use {
                        it.getInputStream().read(ByteArray(4096))
                        it.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: http://books.example.com:${server.localPort}/\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    }
                }.getOrElse { return@thread }
            }
            // The redirect leaves the network, so it isn't followed.
            assertThrows(InsecureAddressException::class.java) {
                http.newCall(Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()).execute()
            }
        }
    }

    /** Answers each path on a local port with [answer]'s status line, headers and body, noting what it was asked. */
    private fun server(asked: MutableList<String> = mutableListOf(), answer: (String) -> String): ServerSocket =
        ServerSocket(0, 8, InetAddress.getLoopbackAddress()).also { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) runCatching {
                    server.accept().use {
                        val line = it.getInputStream().bufferedReader().readLine().orEmpty().substringBeforeLast(" ")
                        synchronized(asked) { asked += line }
                        it.getOutputStream().write("HTTP/1.1 ${answer(line.substringAfter(" "))}".toByteArray())
                    }
                }
            }
        }

    private fun reply(status: String, body: String = "", header: String = "") =
        "$status\r\n${header}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"

    private fun find(text: String) = runBlocking {
        findLibrary(ChekClient.parseAddress(text)) { ChekClient(it, null, OkHttpClient()).checkHealth() }.toString()
    }

    @Test fun anyPageOfALibraryLeadsToIt() {
        server { if (it == "/chek/health") reply("200 OK", """{"status":"ok"}""") else reply("200 OK", "<html>") }.use {
            val top = "127.0.0.1:${it.localPort}"
            assertEquals("http://$top/chek/", find("$top/chek/read/12?x=1"))
            assertEquals("Not a Chek Library", assertThrows(NoLibraryException::class.java) { find("http://$top/other/page") }.failure.title)
        }
    }

    @Test fun anEncryptedAddressNeverTurnsIntoAnUnencryptedOne() {
        // As a redirect from https:// to http:// ends.
        val http = OkHttpClient.Builder().addInterceptor {
            Response.Builder().request(Request.Builder().url("http://nas/health").build()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"status":"ok"}""".toResponseBody()).build()
        }.build()
        val address = "https://nas/".toHttpUrl()
        val error = assertThrows(ChekError.Offline::class.java) { runBlocking { ChekClient(address, null, http).checkHealth() } }
        assertTrue(connectionFailure(address, error).message.contains("leads to an http:// address"))
        assertEquals("http://nas/", runBlocking { ChekClient("http://nas/".toHttpUrl(), null, http).checkHealth() }.toString())
    }

    @Test fun anUntrustedCertificateIsNamedOverWhatHttpSaid() {
        val failure = assertThrows(NoLibraryException::class.java) {
            runBlocking {
                findLibrary(ChekClient.parseAddress("nas:8443")) {
                    throw if (it.isHttps) ChekError.Offline(SSLHandshakeException("no").apply { initCause(CertificateException()) })
                    else ChekError.Server(400, null)
                }
            }
        }.failure
        assertTrue(failure.message, failure.message.contains("certificate"))
        assertFalse(connectionFailure("https://books.example.com/".toHttpUrl(), ChekError.Offline(SSLException("plain"))).message.contains("certificate"))
    }

    @Test fun eachFailureSaysWhatWouldFixIt() {
        val home = "http://192.168.1.20/".toHttpUrl()
        val timeout = ChekError.Offline(SocketTimeoutException())
        assertTrue(connectionFailure(home, timeout).message.contains("192.168.1.20:8080"))
        assertTrue(connectionFailure("http://192.168.1.20:9000/".toHttpUrl(), timeout).message.contains("9000"))
        assertEquals("Not a Chek Library", connectionFailure(home, ChekError.InvalidResponse).title)
        assertEquals("Not a Chek Library", connectionFailure(home, ChekError.NotFound).title)
        assertEquals("This Address Isn't Secure", connectionFailure("http://a.com/".toHttpUrl(), ChekError.Offline(InsecureAddressException("a.com"))).title)
    }

    @Test fun filesThatFailForOneReasonAreListedUnderIt() {
        val cbr = listOf("a.cbr", "b.cbr").map { ImportFailure(it, "Can't Read", "Reads EPUB.") }
        assertEquals("Can't Read\nReads EPUB.\n\na.cbr\nb.cbr", failureSummary(cbr))
        assertEquals("a.cbr\nCan't Read\nReads EPUB.\n\nx.epub\nDamaged", failureSummary(cbr.take(1) + ImportFailure("x.epub", "Damaged", null)))
    }
}
