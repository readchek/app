package page.chek.app

import android.app.Application
import coil3.SingletonImageLoader

class ChekApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: android.content.Context) = container.images
}
