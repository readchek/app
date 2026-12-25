package page.chek.app.library

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Opens the system share sheet with the book's own file. */
fun shareBook(context: Context, book: Book, root: File) {
    val file = book.file(root)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType(book.format)
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, book.title)
        // The clip lets the share sheet preview the file and carries the grant to it.
        clipData = ClipData.newRawUri(book.title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, book.title))
}

private fun mimeType(format: String): String = when (format.lowercase()) {
    "epub" -> "application/epub+zip"
    "pdf" -> "application/pdf"
    "cbz" -> "application/vnd.comicbook+zip"
    "cbr" -> "application/vnd.comicbook-rar"
    "txt" -> "text/plain"
    "md", "markdown" -> "text/markdown"
    "fb2" -> "application/x-fictionbook+xml"
    "mobi", "azw3" -> "application/x-mobipocket-ebook"
    else -> "application/octet-stream"
}
