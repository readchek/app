package page.chek.app.sources

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import page.chek.app.data.api.ChapterOrder
import page.chek.app.data.api.ChekJson
import page.chek.app.data.api.SourceChapter
import page.chek.app.data.api.SourceSeries
import java.io.File

/**
 * What a site last said about a series and the first page of its chapters,
 * kept on the device so the series shows at once while the site answers,
 * and still shows when it can't be reached, as when reading offline.
 */
object SeriesCache {
    @Serializable
    data class Snapshot(
        val version: Int = 1,
        val series: SourceSeries,
        val order: ChapterOrder,
        val chapters: List<SourceChapter>,
        val total: Int? = null,
        val chapterCount: Int? = null,
        val savedAt: Long = System.currentTimeMillis(),
    )

    // Files rather than cache: a few kilobytes a series, and reading offline depends on it.
    private fun file(context: Context, account: String, source: String, series: String) =
        File(context.filesDir, "sourceSeries/${hex(account)}/${hex(source)}/${hex(series)}.json")

    // Ids come from sites, so they're encoded rather than trusted as file names.
    private fun hex(text: String) = text.toByteArray().joinToString("") { "%02x".format(it) }

    suspend fun read(context: Context, account: String, source: String, series: String): Snapshot? = withContext(Dispatchers.IO) {
        runCatching { ChekJson.decodeFromString<Snapshot>(file(context, account, source, series).readText()) }.getOrNull()
    }

    suspend fun write(context: Context, account: String, source: String, snapshot: Snapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val target = file(context, account, source, snapshot.series.id)
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, target.name + ".tmp")
            temporary.writeText(ChekJson.encodeToString(Snapshot.serializer(), snapshot))
            temporary.renameTo(target)
        }
        Unit
    }
}
