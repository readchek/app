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
import page.chek.app.R
import page.chek.app.data.api.PublicationKind
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.zip.ZipFile

/** A file copied into a staging folder of its own, not yet a book. */
internal class StagedFile(val id: String, val folder: File, val incoming: File, val displayName: String)

/**
 * Copies a file into the library and reads what the grid needs from it:
 * title, authors, series and a cover. Runs on an IO dispatcher.
 */
internal object BookImporter {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "heic", "bmp")
    private const val MAX_COVER_BYTES = 64L * 1024 * 1024
    private const val MAX_XML_BYTES = 16L * 1024 * 1024

    /** Copies the file another app or the picker handed over as [uri], ready for [finish]. */
    fun stage(context: Context, uri: Uri, displayName: String, staging: File): StagedFile =
        stage(displayName, { context.contentResolver.openInputStream(uri) }, staging)

    /**
     * Adds the file [open] reads, named [displayName] where it came from:
     * [stage], then [finish].
     *
     * Throws [ImportException], and nothing else, when the file can't be added.
     */
    fun importFile(displayName: String, open: () -> InputStream?, root: File, staging: File, books: List<Book>): ImportOutcome =
        finish(stage(displayName, open, staging), root, books)

    /**
     * Copies the file [open] reads into a folder of its own under [staging].
     * This is the step that waits on the app or service the file comes
     * from, and it touches nothing in the library, so any number can run
     * at once and one that stalls holds back no other file.
     *
     * Throws [ImportException], and nothing else, and leaves nothing behind then.
     */
    fun stage(displayName: String, open: () -> InputStream?, staging: File): StagedFile {
        val id = UUID.randomUUID().toString()
        val folder = File(staging, id)
        try {
            folder.mkdirs()
            val incoming = File(folder, ImportFiles.INCOMING)
            // Another app's file can be gone, or no longer ours to read, by the time it's opened.
            val input = try { open() } catch (e: Exception) { throw ImportException(ImportProblem.CantOpen, e) }
                ?: throw ImportException(ImportProblem.CantOpen)
            input.use { inp -> incoming.outputStream().use { inp.copyTo(it) } }
            if (incoming.length() == 0L) throw ImportException(ImportProblem.Empty)
            return StagedFile(id, folder, incoming, displayName)
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e as? ImportException ?: ImportException(ImportFiles.problemOf(e), e)
        }
    }

    /**
     * Makes a book of a staged file: checks what it is, reads its title and
     * cover, and moves its folder into [root], which happens only once
     * everything about it is ready. So a file that can't be read or an app
     * closed partway leaves no half-made book. A file whose bytes are
     * already one of [books] isn't added again.
     *
     * Call this for one file at a time, with the books as they are then:
     * that is what keeps two copies of one file from both being added, and
     * only one cover in memory.
     *
     * Throws [ImportException], and nothing else, when the file can't be added.
     */
    fun finish(staged: StagedFile, root: File, books: List<Book>): ImportOutcome {
        val id = staged.id
        val folder = staged.folder
        val incoming = staged.incoming
        val displayName = staged.displayName
        try {
            val extension = displayName.substringAfterLast('.', "").lowercase()
            ImportFiles.duplicateOf(incoming, books, root)?.let { return ImportOutcome.AlreadyHere(it) }
            val format = detectFormat(extension, incoming) ?: throw ImportException(ImportProblem.Unsupported)
            val fileName = "book.$format"
            val file = File(folder, fileName)
            if (!incoming.renameTo(file)) throw ImportException(ImportProblem.Other)

            val fallbackTitle = displayName.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Untitled" }
            val kind = kindOf(format)
            val coverFile = File(folder, Book.COVER_NAME)
            var meta = Metadata(fallbackTitle)
            when (format) {
                "epub" -> meta = readEpub(file, coverFile) ?: throw ImportException(ImportProblem.DamagedBook)
                "cbz" -> {
                    val names = runCatching { ZipFile(file).use { zip -> zip.entries().toList().filter { !it.isDirectory }.map { it.name } } }
                        .getOrElse { throw ImportException(ImportProblem.DamagedComic, it) }
                    val first = names.filter { isImage(it) && !it.startsWith("__MACOSX") }.sortedWith(NaturalOrder).firstOrNull()
                        ?: throw ImportException(ImportProblem.NoPages)
                    // A cover is a nicety: a first page that can't be drawn shouldn't block the import.
                    runCatching {
                        ZipFile(file).use { zip ->
                            zip.getEntry(first)?.let { e -> zip.getInputStream(e).use { ImportFiles.readCapped(it, MAX_COVER_BYTES) } }
                        }?.let { saveCover(it, coverFile) }
                    }.onFailure { coverFile.delete() }
                    meta = meta.copy(hasCover = coverFile.exists() && coverFile.length() > 0)
                }
                "cbt" -> {
                    val image = runCatching { tarFirstImage(file) }.getOrElse { throw ImportException(ImportProblem.DamagedComic, it) }
                        ?: throw ImportException(ImportProblem.NoPages)
                    runCatching { saveCover(image, coverFile) }.onFailure { coverFile.delete() }
                    meta = meta.copy(hasCover = coverFile.exists() && coverFile.length() > 0)
                }
                "pdf" -> {
                    // The magic bytes already say it's a PDF. A cover is a nicety: a renderer
                    // that can't draw this file (or a device without one) shouldn't block the import.
                    runCatching { renderPdfCover(file, coverFile) }.onFailure { coverFile.delete() }
                    meta = meta.copy(hasCover = coverFile.exists() && coverFile.length() > 0)
                }
            }
            val book = Book(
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
            // Only a finished folder is ever seen among the books.
            root.mkdirs()
            if (!folder.renameTo(File(root, id))) throw ImportException(ImportProblem.Other)
            return ImportOutcome.Added(book)
        } catch (e: Throwable) {
            throw e as? ImportException ?: ImportException(ImportFiles.problemOf(e), e)
        } finally {
            // Gone already when it became the book's folder.
            folder.deleteRecursively()
        }
    }

    fun kindOf(format: String): PublicationKind = when (format) {
        "epub" -> PublicationKind.Book
        "pdf" -> PublicationKind.Pdf
        "txt", "md" -> PublicationKind.Text
        else -> PublicationKind.Comic
    }

    /** The file's name where it came from, for titles and for saying what became of it. */
    fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.import_unnamed_file)

    /**
     * The format by extension, checked against the file's first bytes, since
     * files from other apps often arrive with no name or the wrong one.
     */
    internal fun detectFormat(extension: String, file: File): String? {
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
            parse(zip.getInputStream(container).use { ImportFiles.readCapped(it, MAX_XML_BYTES) } ?: return null) { p ->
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
            parse(zip.getInputStream(opfEntry).use { ImportFiles.readCapped(it, MAX_XML_BYTES) } ?: return null) { p ->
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
                // A cover is a nicety: one that can't be read or drawn shouldn't block the import.
                runCatching {
                    zip.getEntry(path)?.let { entry ->
                        zip.getInputStream(entry).use { ImportFiles.readCapped(it, MAX_COVER_BYTES) }?.let { saveCover(it, coverFile) }
                    }
                }.onFailure { coverFile.delete() }
                hasCover = coverFile.exists() && coverFile.length() > 0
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

    /** The first image in a tar, by natural order of names, or null when it has none. Throws for a file that isn't a tar. */
    internal fun tarFirstImage(file: File): ByteArray? = RandomAccessFile(file, "r").use { raf ->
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
            val size = cString(header, 124, 12).trim().toLongOrNull(8) ?: throw java.io.IOException("not a tar archive")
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
        // Too large to make a cover from, but still a comic with pages.
        if (first.third > MAX_COVER_BYTES) return@use ByteArray(0)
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
