package page.chek.app.data

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Writes the app's small JSON stores. Stores change from the main thread
 * and from background checks at once, so every write goes through one
 * thread, in order, and lands whole: a temporary file renamed over the
 * old one, so a crash mid-write never leaves half a file to read next launch.
 */
object StoreFiles {
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "chek-store-writer").apply { isDaemon = true } }
    private val locks = ConcurrentHashMap<String, Any>()

    /** Writes [text] to [file] now, on the calling thread. */
    fun write(file: File, text: String) {
        val lock = locks.getOrPut(file.absolutePath) { Any() }
        synchronized(lock) {
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(text)
            if (!temporary.renameTo(file)) {
                file.delete()
                temporary.renameTo(file)
            }
        }
    }

    /**
     * Writes what [text] gives to [file] on the store thread, after any
     * write asked for before it. [text] runs there, so it reads the store's
     * value as it is then, and a write queued late never lands older data.
     */
    fun writeLater(file: File, text: () -> String) {
        writer.execute { runCatching { write(file, text()) } }
    }

    /** Waits until every write asked for so far has landed. */
    fun flush() {
        writer.submit {}.get()
    }

    /** Reads [file], or null when it's missing or unreadable. */
    fun read(file: File): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
}
