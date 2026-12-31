package page.chek.app

import android.app.Application
import coil3.SingletonImageLoader
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import page.chek.app.reader.sendUnsentPlaces

class ChekApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Places read while a server couldn't be reached go up now.
        val container = container
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { runCatching { container.sendUnsentPlaces() } }
    }

    override fun newImageLoader(context: android.content.Context) = container.images
}
