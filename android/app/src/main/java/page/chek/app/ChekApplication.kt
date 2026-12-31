package page.chek.app

import android.app.Application
import coil3.SingletonImageLoader
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import page.chek.app.library.library
import page.chek.app.reader.progress
import page.chek.app.reader.sendUnsentPlaces
import kotlin.concurrent.thread

class ChekApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Both stores read their whole file when first asked for, which takes
        // longer the larger the library. Asking now, on another thread, has
        // that under way while the first screen is being built, instead of
        // starting it on the main thread when that screen asks.
        thread(name = "chek-warm-up", isDaemon = true) {
            container.progress
            container.library
        }
        // Places read while a server couldn't be reached go up now.
        val container = container
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { runCatching { container.sendUnsentPlaces() } }
    }

    override fun newImageLoader(context: android.content.Context) = container.images
}
