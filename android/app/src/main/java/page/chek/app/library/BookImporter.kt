package page.chek.app.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import page.chek.app.data.api.PublicationKind
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.zip.ZipFile

/** Why a file couldn't be added, in the words the alert shows. */
class ImportException(val title: String, val recovery: String?) : Exception(title)

/**
 * Copies a file into the library and reads what the grid needs from it:
 * title, authors, series and a cover. Runs on an IO dispatcher.
 */
internal object BookImporter {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "heic", "bmp")
    private const val MAX_COVER_BYTES = 64L * 1024 * 1024

    fun import(context: Context, uri: Uri, root: File): Book {
        val displayName = displayName(context, uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Book"
        val id = UUID.randomUUID().toString()
        val folder = File(root, id).apply { mkdirs() }
        try {
            val extension = displayName.substringAfterLast('.', "").lowercase()
            val staging = File(folder, "incoming")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw ImportException("Couldn't Open the File", "It may have been moved or deleted. Try adding it again.")
            input.use { inp -> staging.outputStream().use { inp.copyTo(it) } }
            val format = detectFormat(extension, staging)
                ?: throw ImportException(
                    "Chek Can't Read This Kind of File",
                    "Chek reads EPUB, PDF, CBZ, CBT, plain text and Markdown files.",
                )
            val fileName = "book.$format"
            val file = File(folder, fileName)
            if (!staging.renameTo(file)) throw ImportException("Couldn't Add the File", "There may not be enough space on this device.")

            val fallbackTitle = displayName.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Untitled" }
            val kind = kindOf(format)
            val coverFile = File(folder, Book.COVER_NAME)
            var meta = Metadata(fallbackTitle)
            when (format) {
                "epub" -> meta = readEpub(file, coverFile) ?: throw ImportException(
                    "This Book Can't Be Opened",
                    "The EPUB file is damaged or isn't a valid EPUB.",
                )
                "cbz" -> {
                    val names = runCatching { ZipFile(file).use { zip -> zip.entries().toList().filter { !it.isDirectory }.map { it.name } } }
                        .getOrElse { throw ImportException("This Comic Can't Be Opened", "The file is damaged or isn't a valid CBZ.") }
                    val first = names.filter { isImage(it) && !it.startsWith("__MACOSX") }.sortedWith(NaturalOrder).firstOrNull()
                        ?: throw ImportException("This Comic Has No Pages", "Chek couldn't find any images in it.")
                    ZipFile(file).use { zip -> zip.getEntry(first)?.let { e -> zip.getInputStream(e).use { saveCover(it.readBytes(), coverFile) } } }
                    meta = meta.copy(hasCover = coverFile.exists())
                }
                "cbt" -> {
                    tarFirstImage(file)?.let { saveCover(it, coverFile) }
                        ?: throw ImportException("This Comic Has No Pages", "Chek couldn't find any images in it.")
                    meta = meta.copy(hasCover = coverFile.exists())
                }
                "pdf" -> {
                    // The magic bytes already say it's a PDF. A cover is a nicety: a renderer
                    // that can't draw this file (or a device without one) shouldn't block the import.
                    runCatching { renderPdfCover(file, coverFile) }.onFailure { coverFile.delete() }
                    meta = meta.copy(hasCover = coverFile.exists() && coverFile.length() > 0)
                }
            }
            return Book(
                id = id,
                title = meta.title.ifBlank { fallbackTitle },
                authors = meta.authors.joinToString(", "),
                seriesTitle = meta.series,
                seriesPosition = meta.seriesPosition,
                format = format,
                kind = kind,
                fileName = fileName,
                fileSize = file.length(),
                hasCover = meta.hasCover,
            )
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e as? ImportException ?: ImportException("Couldn't Add the File", e.message)
        }
    }

    fun kindOf(format: String): PublicationKind = when (format) {
        "epub" -> PublicationKind.Book
        "pdf" -> PublicationKind.Pdf
        "txt", "md" -> PublicationKind.Text
        else -> PublicationKind.Comic
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /**
     * The format by extension, checked against the file's first bytes, since
     * files from other apps often arrive with no name or the wrong one.
     */
    private fun detectFormat(extension: String, file: File): String? {
        val head = ByteArray(560)
        val read = file.inputStream().use { it.read(head) }
        if (read <= 0) return null
        val isZip = read >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        val isPdf = read >= 5 && String(head, 0, 5, Charsets.US_ASCII) == "%PDF-"
        val isTar = read >= 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar"
        return when {
            isPdf -> "pdf"
            isZip && (extension == "epub" || zipIsEpub(file)) -> "epub"
            isZip -> "cbz"
            isTar || extension == "cbt" || extension == "tar" -> "cbt"
            extension == "md" || extension == "markdown" -> "md"
            extension == "txt" || extension == "text" -> "txt"
            else -> null
        }
    }

    private fun zipIsEpub(file: File): Boolean = runCatching {
        ZipFile(file).use { it.getEntry("META-INF/container.xml") != null }
    }.getOrDefault(false)

    private fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in imageExtensions

    data class Metadata(
        val title: String,
        val authors: List<String> = emptyList(),
        val series: String? = null,
        val seriesPosition: Double? = null,
        val hasCover: Boolean = false,
    )

    private fun readEpub(file: File, coverFile: File): Metadata? = runCatching {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml") ?: return null
            var opfPath: String? = null
            parse(zip.getInputStream(container).readBytes()) { p ->
                if (p.eventType == XmlPullParser.START_TAG && p.name == "rootfile" && opfPath == null) {
                    opfPath = p.getAttributeValue(null, "full-path")
                }
            }
            val opfEntry = opfPath?.let { zip.getEntry(it) } ?: return null
            val base = opfPath!!.substringBeforeLast('/', "")
            var title: String? = null
            val authors = mutableListOf<String>()
            var series: String? = null
            var seriesIndex: Double? = null
            var coverId: String? = null
            data class Item(val id: String, val href: String, val type: String, val properties: String)
            val items = mutableListOf<Item>()
            var textTarget: String? = null
            val text = StringBuilder()
            parse(zip.getInputStream(opfEntry).readBytes()) { p ->
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name.substringAfter(':')) {
                        "title" -> if (title == null) { textTarget = "title"; text.clear() }
                        "creator" -> { textTarget = "creator"; text.clear() }
                        "meta" -> {
                            val name = p.getAttributeValue(null, "name")
                            val content = p.getAttributeValue(null, "content")
                            val property = p.getAttributeValue(null, "property")
                            when {
                                name == "cover" -> coverId = content
                                name == "calibre:series" -> series = content
                                name == "calibre:series_index" -> seriesIndex = content?.toDoubleOrNull()
                                property == "belongs-to-collection" -> { textTarget = "collection"; text.clear() }
                                property == "group-position" -> { textTarget = "position"; text.clear() }
                            }
                        }
                        "item" -> items += Item(
                            p.getAttributeValue(null, "id") ?: "",
                            p.getAttributeValue(null, "href") ?: "",
                            p.getAttributeValue(null, "media-type") ?: "",
                            p.getAttributeValue(null, "properties") ?: "",
                        )
                    }
                    XmlPullParser.TEXT -> if (textTarget != null) text.append(p.text)
                    XmlPullParser.END_TAG -> {
                        val value = text.toString().trim()
                        when (textTarget) {
                            "title" -> if (p.name.endsWith("title")) title = value
                            "creator" -> if (value.isNotEmpty()) authors += value
                            "collection" -> if (series == null && value.isNotEmpty()) series = value
                            "position" -> if (seriesIndex == null) seriesIndex = value.toDoubleOrNull()
                        }
                        textTarget = null
                    }
                }
            }
            val cover = items.firstOrNull { "cover-image" in it.properties.split(' ') }
                ?: items.firstOrNull { it.id == coverId && it.type.startsWith("image/") }
                ?: items.firstOrNull { it.type.startsWith("image/") && ("cover" in it.id.lowercase() || "cover" in it.href.lowercase()) }
            var hasCover = false
            if (cover != null) {
                val path = resolve(base, cover.href)
                zip.getEntry(path)?.takeIf { it.size in 0..MAX_COVER_BYTES }?.let { entry ->
                    zip.getInputStream(entry).use { saveCover(it.readBytes(), coverFile) }
                    hasCover = coverFile.exists()
                }
            }
            Metadata(title ?: "", authors, series, seriesIndex, hasCover)
        }
    }.getOrNull()

    private fun resolve(base: String, href: String): String {
        val decoded = Uri.decode(href.substringBefore('#'))
        val parts = (if (base.isEmpty()) decoded else "$base/$decoded").split('/')
        val out = ArrayDeque<String>()
        for (part in parts) when (part) {
            "", "." -> Unit
            ".." -> out.removeLastOrNull()
            else -> out.addLast(part)
        }
        return out.joinToString("/")
    }

    private fun parse(bytes: ByteArray, onEvent: (XmlPullParser) -> Unit) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(bytes.inputStream(), null)
        while (parser.next() != XmlPullParser.END_DOCUMENT) onEvent(parser)
    }

    /** The first image in a tar, by natural order of names. */
    private fun tarFirstImage(file: File): ByteArray? = RandomAccessFile(file, "r").use { raf ->
        val images = mutableListOf<Triple<String, Long, Long>>()
        val header = ByteArray(512)
        var offset = 0L
        var longName: String? = null
        while (offset + 512 <= raf.length()) {
            raf.seek(offset)
            raf.readFully(header)
            if (header.all { it == 0.toByte() }) break
            val name = cString(header, 0, 100)
            val prefix = if (String(header, 257, 5, Charsets.US_ASCII) == "ustar") cString(header, 345, 155) else ""
            val size = cString(header, 124, 12).trim().toLongOrNull(8) ?: return@use null
            if (size < 0 || offset + 512 + size > raf.length()) break
            val type = header[156].toInt().toChar()
            val data = offset + 512
            when (type) {
                'L' -> longName = ByteArray(size.coerceAtMost(4096).toInt()).also { raf.seek(data); raf.readFully(it) }
                    .toString(Charsets.UTF_8).trimEnd('\u0000')
                '0', '\u0000' -> {
                    val full = longName ?: if (prefix.isEmpty()) name else "$prefix/$name"
                    longName = null
                    if (isImage(full)) images += Triple(full, data, size)
                }
                else -> longName = null
            }
            offset = data + (size + 511) / 512 * 512
        }
        val first = images.sortedWith { a, b -> NaturalOrder.compare(a.first, b.first) }.firstOrNull() ?: return@use null
        if (first.third > MAX_COVER_BYTES) return@use null
        ByteArray(first.third.toInt()).also { raf.seek(first.second); raf.readFully(it) }
    }

    private fun cString(bytes: ByteArray, start: Int, length: Int): String {
        var end = start
        while (end < start + length && bytes[end] != 0.toByte()) end++
        return String(bytes, start, end - start, Charsets.UTF_8)
    }

    /** Scales a cover to grid size and keeps it as a JPEG beside the book. */
    private fun saveCover(bytes: ByteArray, target: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 600) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        writeJpeg(bitmap, target)
    }

    private fun writeJpeg(bitmap: Bitmap, target: File) {
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
    }

    private fun renderPdfCover(file: File, target: File) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount == 0) return
                renderer.openPage(0).use { page ->
                    val width = 600
                    val height = (width.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 2400)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    // PDF pages are transparent where nothing is drawn.
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    writeJpeg(bitmap, target)
                }
            }
        }
    }
}
