package page.chek.app.reader

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import page.chek.app.AppContainer
import java.io.File
import java.util.zip.ZipFile

/** One image inside a CBZ on this device, loaded without unpacking the archive. */
data class CbzPage(val file: File, val entry: String)

private class CbzFetcher(private val page: CbzPage) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val buffer = Buffer()
        ZipFile(page.file).use { zip ->
            val entry = zip.getEntry(page.entry) ?: error("The page is missing from the archive.")
            zip.getInputStream(entry).use { buffer.readFrom(it) }
        }
        SourceFetchResult(
            source = ImageSource(source = buffer, fileSystem = FileSystem.SYSTEM),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    class Factory : Fetcher.Factory<CbzPage> {
        override fun create(data: CbzPage, options: Options, imageLoader: ImageLoader): Fetcher = CbzFetcher(data)
    }
}

/** The app's image loader, plus pages read straight from CBZ files. */
val AppContainer.readerImages: ImageLoader
    get() = single("readerImages") { app ->
        app.images.newBuilder().components { add(CbzFetcher.Factory()) }.build()
    }

private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp", "heic", "heif")

/** A CBZ's pages in reading order: images only, sorted as people number them. */
fun cbzPages(file: File): List<CbzPage> = ZipFile(file).use { zip ->
    zip.entries().asSequence()
        .filter { !it.isDirectory }
        .map { it.name }
        .filter { name ->
            val base = name.substringAfterLast('/')
            !base.startsWith(".") && !name.startsWith("__MACOSX") &&
                base.substringAfterLast('.', "").lowercase() in imageExtensions
        }
        .sortedWith(NaturalOrder)
        .map { CbzPage(file, it) }
        .toList()
}

/** Compares names with their runs of digits as numbers, so page 2 comes before page 10. */
object NaturalOrder : Comparator<String> {
    private val parts = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = parts.findAll(a.lowercase()).map { it.value }.toList()
        val y = parts.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val result = if (p[0].isDigit() && q[0].isDigit()) {
                val n = p.trimStart('0').ifEmpty { "0" }
                val m = q.trimStart('0').ifEmpty { "0" }
                if (n.length != m.length) n.length - m.length else n.compareTo(m)
            } else {
                p.compareTo(q)
            }
            if (result != 0) return result
        }
        return x.size - y.size
    }
}
