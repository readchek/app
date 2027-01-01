package page.chek.app.sources

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import page.chek.app.data.servers.ServerStore
import java.util.concurrent.CopyOnWriteArrayList

/** When the app has libraries look for new versions of their sites, and what it does with one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KeepSitesCurrentTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val asked = CopyOnWriteArrayList<String>()
    private val site = """{"id":"example","name":"Example","version":"1.0.0","repositoryId":7,"update":"1.1.0"}"""

    /** Every library answers the same: one repository, with a new version of the one site added. */
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val line = "${request.method} ${request.url.host}${request.url.encodedPath}"
        asked += line
        val body = when {
            line.endsWith("/auth/sign-in") -> """{"token":"secret","user":{"id":1,"name":"reader"}}"""
            line.endsWith("/extension-repositories") -> """{"items":[{"id":7,"url":"https://sites.example/index.json"}]}"""
            line.endsWith("/me/extensions") -> """{"items":[$site]}"""
            line.endsWith("/me/extensions/example") -> site
            else -> "{}"
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val context = RuntimeEnvironment.getApplication()
    private val servers = ServerStore(context, http)
    private val updates = SiteUpdates(context, servers, SourceFormats(context))

    private fun signIn(host: String) = runBlocking { servers.signIn("https://$host/", null, "reader", "password") }
    private fun refreshes(host: String) = asked.count { it == "POST $host/api/v1/extension-repositories/7/refresh" }
    private fun installs(host: String) = asked.count { it == "PUT $host/api/v1/me/extensions/example" }
    private fun openApp() = compose.setContent { KeepSitesCurrent(updates, servers) }
    private fun waitForCheck(account: String) =
        compose.waitUntil(10_000) {
            // The check runs on the main thread, which Robolectric only moves along when told.
            shadowOf(Looper.getMainLooper()).idle()
            account in updates.pending.value && updates.checking.value.isEmpty()
        }

    @Test fun openingTheAppInstallsNewVersionsOnce() {
        val account = signIn("one.example")
        openApp()
        waitForCheck(account.id)
        assertEquals(1, refreshes("one.example"))
        assertEquals(1, installs("one.example"))

        // Back in the app soon after, nothing is asked again.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, refreshes("one.example"))
        assertEquals(1, asked.count { it == "GET one.example/api/v1/extension-repositories" })
    }

    @Test fun aLibrarySignedInToLaterIsCheckedToo() {
        openApp()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), asked.toList())
        val account = signIn("two.example")
        waitForCheck(account.id)
        assertEquals(1, installs("two.example"))
    }

    @Test fun versionsOnlyWaitWhenAutomaticUpdatesAreOff() {
        val account = signIn("three.example")
        runBlocking { updates.setAutomatic(account.id, false) }
        openApp()
        waitForCheck(account.id)
        assertEquals(1, refreshes("three.example"))
        assertEquals(0, installs("three.example"))
        assertEquals(mapOf(account.id to 1), updates.pending.value)
    }
}
