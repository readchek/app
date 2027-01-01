package page.chek.app.reader

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.Locator
import java.io.File
import java.io.FileInputStream

private const val HOST = "appassets.androidplatform.net"
private const val ORIGIN = "https://$HOST"
private const val READER = "/assets/reader/"
private const val FRAME = "${READER}frame/"

// The server sends these with the web app; here the app is its own server.
// The host page takes scripts, styles and the book's file from the app only.
private const val HOST_POLICY =
    "default-src 'self'; connect-src 'self'; img-src 'self' blob: data:; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

// A book's pages: the reader's own scripts, the book's styles, pictures and
// fonts as blob URLs, and nothing from the network.
private const val FRAME_POLICY =
    "default-src 'none'; script-src 'self'; style-src 'unsafe-inline' blob:; img-src blob: data:; font-src blob: data:; media-src blob:; base-uri 'none'; form-action 'none'; frame-ancestors 'self'"

/** The page past the last one, or before the first, when there's something there. */
data class BookEnd(val label: String, val title: String?)

/**
 * A book in Chek Reader for the web. The host page and the reader are app
 * assets, and the book's file is served beside them at /book/, so ES
 * modules and the reader's sandboxed frames all load from one https origin.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BookReader(
    session: ReaderSession,
    book: OpenedContent.Book,
    settings: ReaderSettings,
    theme: ResolvedTheme,
    after: BookEnd?,
    before: BookEnd?,
    onTap: () -> Unit,
    onLeave: (toward: String) -> Unit,
    onFailure: (ReaderFailure) -> Unit,
    modifier: Modifier = Modifier,
    comments: ChapterEndComments? = null,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    val context = LocalContext.current
    val currentTap by rememberUpdatedState(onTap)
    val currentLeave by rememberUpdatedState(onLeave)
    val currentFailure by rememberUpdatedState(onFailure)
    val currentSettings by rememberUpdatedState(settings)
    val currentTheme by rememberUpdatedState(theme)
    val currentComments by rememberUpdatedState(comments)
    // Text follows the system's font size too, as it does everywhere else.
    val systemScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val currentSystemScale by rememberUpdatedState(systemScale)

    val webView = remember {
        val loader = WebViewAssetLoader.Builder()
            .setDomain(HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler("/book/", BookFileHandler(book.file, book.format))
            .build()
        WebView(context).apply {
            this.settings.javaScriptEnabled = true
            this.settings.domStorageEnabled = true
            // The reader's files come through the loader below, never from files or content providers.
            this.settings.allowFileAccess = false
            this.settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            this.settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            this.settings.allowUniversalAccessFromFileURLs = false
            this.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            this.settings.javaScriptCanOpenWindowsAutomatically = false
            this.settings.setSupportMultipleWindows(false)
            this.settings.setGeolocationEnabled(false)
            setBackgroundColor(theme.background.toArgb())
            webViewClient = object : WebViewClient() {
                // Everything the reader shows is an app asset or the book's file, answered here
                // with the policy for its page. Data URLs hold what they show. Nothing else is
                // answered, whatever its scheme, so a book reaches neither the network nor the device.
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url
                    if (url.scheme == "data") return null
                    val response = (if (url.scheme == "https" && url.host == HOST) loader.shouldInterceptRequest(url) else null)
                        ?: return WebResourceResponse(null, null, 403, "Forbidden", emptyMap(), null)
                    val path = url.path.orEmpty()
                    val policy = when {
                        path.startsWith(FRAME) -> FRAME_POLICY
                        path.startsWith(READER) -> HOST_POLICY
                        // The book's file is data the host page fetches, never a page.
                        else -> "default-src 'none'; sandbox"
                    }
                    response.responseHeaders = response.responseHeaders.orEmpty() + mapOf(
                        "Content-Security-Policy" to policy,
                        "X-Content-Type-Options" to "nosniff",
                        "Referrer-Policy" to "no-referrer",
                    )
                    return response
                }

                // Nothing navigates: the host page stays where it is, and a book's frames stay
                // on the reader's own frame page. WebView doesn't ask about http and https in
                // frames, which shouldInterceptRequest refuses instead. A frame's first, empty
                // document and the blob documents the old comment here spoke of are let be;
                // they hold no book content and reach nothing.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    val ours = url.scheme == "https" && url.host == HOST
                    return when {
                        request.isForMainFrame -> !(ours && url.path == "${READER}host.html")
                        ours -> !url.path.orEmpty().startsWith(FRAME)
                        else -> url.scheme !in setOf("blob", "about")
                    }
                }

                // Left unhandled, a renderer killed for memory takes the whole app with it.
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    currentFailure(ReaderFailure.Other("The book stopped drawing. Try opening it again."))
                    return true
                }
            }
        }
    }

    // Whether the page has answered at all, so a page that never loads ends in a failure, not a blank screen.
    var answered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(45_000)
        if (!answered) currentFailure(ReaderFailure.Other("The book's page didn't load. Try opening it again."))
    }

    // A link out of the book, waiting for the reader to say whether to open it.
    var link by remember { mutableStateOf<Uri?>(null) }

    val bridge = remember {
        BookBridge { message ->
            val type = message["type"]?.jsonPrimitive?.contentOrNull
            if (type == "opened" || type == "failed") answered = true
            when (type) {
                "ready" -> webView.evaluateJavascript(
                    "window.chek.setComments(${currentComments?.count?.takeIf { it > 0 }?.let { JsonPrimitive(commentsLabel(it)) } ?: JsonNull});" +
                    "window.chek.open(${openConfig(book, session.item.title, currentSettings, currentTheme, currentSystemScale, session.start, session.item.startsAtEnd, after, before)})",
                    null,
                )
                "opened" -> {
                    session.toc = flatToc(message["toc"])
                    session.bookRightToLeft = message["rtl"]?.jsonPrimitive?.booleanOrNull == true
                }
                "location" -> {
                    val locator = message["locator"]?.let { ChekJson.decodeFromJsonElement(Locator.serializer(), it) } ?: return@BookBridge
                    val position = message["position"]?.jsonPrimitive?.intOrNull ?: 1
                    val count = message["positionCount"]?.jsonPrimitive?.intOrNull ?: 1
                    val atEnd = message["atEnd"]?.jsonPrimitive?.booleanOrNull == true
                    val total = locator.locations.totalProgression ?: 0.0
                    val page = (message["page"]?.jsonPrimitive?.intOrNull ?: 0) + 1
                    val pageCount = message["pageCount"]?.jsonPrimitive?.intOrNull ?: 1
                    val chapter = message["chapter"]?.jsonPrimitive?.contentOrNull
                    val edge = message["edge"]?.jsonPrimitive?.contentOrNull
                    session.onLocation(
                        ReaderLocation(
                            locator = locator,
                            progression = if (atEnd) 1.0 else total,
                            position = position,
                            count = count,
                            chapter = chapter,
                            atEnd = atEnd,
                            label = when {
                                edge == "after" -> "Finished"
                                chapter != null -> "$chapter · Page $page of $pageCount"
                                else -> "Page $page of $pageCount"
                            },
                            scrubsPages = false,
                            turned = message["turned"]?.jsonPrimitive?.booleanOrNull ?: false,
                        )
                    )
                }
                "chapterAt" -> session.scrubChapter = message["title"]?.jsonPrimitive?.contentOrNull
                "tap" -> currentTap()
                "comments" -> currentComments?.open?.invoke()
                "leave" -> currentLeave(message["toward"]?.jsonPrimitive?.contentOrNull ?: "after")
                // A book's link leaves the app only as a secure web address, and only once
                // the reader has seen where it goes and agreed.
                "link" -> message["url"]?.jsonPrimitive?.contentOrNull?.let(Uri::parse)
                    ?.takeIf { it.scheme == "https" && !it.host.isNullOrEmpty() && it.userInfo == null }
                    ?.let { link = it }
                "failed" -> currentFailure(
                    if (message["drm"]?.jsonPrimitive?.booleanOrNull == true) ReaderFailure.Protected
                    else ReaderFailure.Other(message["message"]?.jsonPrimitive?.contentOrNull)
                )
            }
        }
    }

    DisposableEffect(webView) {
        // The host page alone is given `ChekHost`. addJavascriptInterface would give it to
        // every frame, a book's included. A message counts only from the top document at the
        // app's own origin.
        val listens = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        if (listens) {
            WebViewCompat.addWebMessageListener(webView, "ChekHost", setOf(ORIGIN)) { _, message, origin, isMainFrame, _ ->
                if (isMainFrame && origin.scheme == "https" && origin.host == HOST) message.data?.let(bridge::post)
            }
            webView.loadUrl("$ORIGIN${READER}host.html")
        } else {
            currentFailure(ReaderFailure.Other("Update Android System WebView to read this book."))
        }
        session.navigator = object : ReaderNavigator {
            override fun next() = webView.evaluateJavascript("window.chek.next()", null)
            override fun previous() = webView.evaluateJavascript("window.chek.previous()", null)
            override fun goToProgression(progression: Double) =
                webView.evaluateJavascript("window.chek.goToProgression($progression)", null)
            override fun goTo(locator: Locator) =
                webView.evaluateJavascript("window.chek.goTo(${ChekJson.encodeToString(Locator.serializer(), locator)})", null)
            override fun chapterAt(progression: Double) =
                webView.evaluateJavascript("window.chek.chapterAt($progression)", null)
            override fun goToHref(href: String) =
                webView.evaluateJavascript("window.chek.goToHref(${JsonPrimitive(href)})", null)
        }
        onDispose {
            bridge.close()
            session.navigator = null
            if (listens) WebViewCompat.removeWebMessageListener(webView, "ChekHost")
            webView.destroy()
        }
    }

    LaunchedEffect(settings, theme, systemScale) {
        webView.setBackgroundColor(theme.background.toArgb())
        webView.evaluateJavascript(
            "window.chek.setPreferences(${preferences(settings, theme, systemScale)}, ${JsonPrimitive(theme.css)})",
            null,
        )
    }

    // As on iOS, the end page names the comments only when there are some.
    val commentLine = comments?.count?.takeIf { it > 0 }?.let(::commentsLabel)
    LaunchedEffect(commentLine, accent) {
        accent?.let {
            val css = String.format("#%06X", 0xFFFFFF and it.toArgb())
            webView.evaluateJavascript("document.documentElement.style.setProperty('--chek-accent', '$css')", null)
        }
        webView.evaluateJavascript("window.chek?.setComments(${commentLine?.let { JsonPrimitive(it) } ?: JsonNull})", null)
    }

    AndroidView(factory = { webView }, modifier = modifier.fillMaxSize())

    link?.let { target ->
        AlertDialog(
            onDismissRequest = { link = null },
            title = { Text("Open ${target.host}?") },
            text = { Text("This link leaves the book and opens in your browser: $target") },
            confirmButton = {
                TextButton(onClick = {
                    link = null
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, target).addCategory(Intent.CATEGORY_BROWSABLE)) }
                }) { Text("Open Link") }
            },
            dismissButton = { TextButton(onClick = { link = null }) { Text("Cancel") } },
        )
    }
}

/**
 * Hears the host page, and hands each message to the main thread. Messages
 * can still be queued when the reader closes, so once [close]d nothing
 * reaches the destroyed WebView.
 */
private class BookBridge(private val receive: (JsonObject) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false

    fun post(json: String) {
        if (closed) return
        val message = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return
        // A message the app can't read (a locator it doesn't decode) is dropped, not thrown on the main thread.
        main.post { if (!closed) runCatching { receive(message) } }
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
    }
}

/** Serves the one book file, whatever name the page asks for under /book/. */
private class BookFileHandler(private val file: File, format: String) : WebViewAssetLoader.PathHandler {
    private val type = when (format) {
        "epub" -> "application/epub+zip"
        "txt", "text" -> "text/plain"
        "md", "markdown" -> "text/markdown"
        "html" -> "text/html"
        else -> "application/octet-stream"
    }

    // The page reads the whole file with one fetch, so ranges aren't needed. A missing file answers 404, which the page reports.
    override fun handle(path: String): WebResourceResponse? = runCatching {
        WebResourceResponse(type, null, FileInputStream(file)).apply {
            responseHeaders = mapOf("Content-Length" to file.length().toString(), "Cache-Control" to "no-store")
        }
    }.getOrElse { WebResourceResponse(type, null, 404, "Not Found", emptyMap(), null) }
}

private fun preferences(settings: ReaderSettings, theme: ResolvedTheme, systemScale: Float) = buildJsonObject {
    put("fontScale", settings.fontScale * systemScale)
    put("theme", theme.value)
    put("font", settings.font.value)
    put("lineHeight", settings.lineSpacing.value)
    put("marginScale", settings.margins.value)
}

private fun openConfig(
    book: OpenedContent.Book,
    title: String,
    settings: ReaderSettings,
    theme: ResolvedTheme,
    systemScale: Float,
    start: Locator?,
    atEnd: Boolean,
    after: BookEnd?,
    before: BookEnd?,
): String {
    fun end(end: BookEnd?): JsonElement = end?.let {
        buildJsonObject {
            put("label", it.label)
            it.title?.let { title -> put("title", title) }
        }
    } ?: JsonNull
    return buildJsonObject {
        put("url", "/book/${Uri.encode(book.file.name)}")
        put("format", book.format)
        put("fileName", book.file.name)
        // A source chapter is bare HTML, so its title comes from here.
        put("title", title)
        put("preferences", preferences(settings, theme, systemScale))
        put("background", theme.css)
        put("start", start?.let { ChekJson.encodeToJsonElement(Locator.serializer(), it) } ?: JsonNull)
        put("atEnd", atEnd)
        put("after", end(after))
        put("before", end(before))
    }.toString()
}

private fun flatToc(element: JsonElement?, depth: Int = 0): List<TocEntry> {
    val items = (element as? JsonArray) ?: return emptyList()
    return items.flatMap { item ->
        val entry = item.jsonObject
        val title = entry["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val href = entry["href"]?.jsonPrimitive?.contentOrNull.orEmpty()
        listOf(TocEntry(title, href, depth)) + flatToc(entry["children"]?.jsonArray, depth + 1)
    }
}

