package page.chek.app.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import page.chek.app.LocalApp
import page.chek.app.R
import page.chek.app.nav.AppTab
import page.chek.app.nav.LocalRouter
import page.chek.app.reader.ReadingStatus
import kotlin.math.roundToInt

/** Spacing shared by every screen, so edges and gaps line up. */
object Metrics {
    val margin = 16.dp
    val coverSpacing = 12.dp
    val gridRowSpacing = 20.dp
    val sectionSpacing = 24.dp
    val captionSpacing = 6.dp
    val featuredCoverWidth = 150.dp
    val shelfCoverWidth = 108.dp
    val rowCoverWidth = 44.dp
    val gridMinCover = 100.dp
}

/** The MIME types the picker offers: everything Chek reads. */
val BookMimeTypes = arrayOf(
    "application/epub+zip",
    "application/pdf",
    "application/vnd.comicbook+zip",
    "application/x-cbz",
    "application/x-cbr",
    "application/vnd.comicbook+tar",
    "application/x-cbt",
    "application/zip",
    "application/x-tar",
    "text/plain",
    "text/markdown",
    "text/x-markdown",
    // Many file managers label comics with no type at all.
    "application/octet-stream",
)

/** Shows the system picker and adds what's chosen to the library. */
@Composable
fun rememberBookPicker(): () -> Unit {
    val library = LocalApp.current.library
    val router = LocalRouter.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            // To where they'll appear, which shows them arriving.
            router.select(AppTab.Library)
            library.importBooks(uris)
        }
    }
    return { launcher.launch(BookMimeTypes) }
}

/**
 * Every file that couldn't be added, under the reason they share, so a
 * folder of one unsupported kind doesn't say so once per file.
 */
fun failureSummary(failures: List<ImportFailure>): String =
    failures.groupBy { it.title to it.recovery }.entries.joinToString("\n\n") { (reason, files) ->
        if (files.size == 1) listOfNotNull(files[0].fileName, reason.first, reason.second).joinToString("\n")
        else (listOfNotNull(reason.first, reason.second) + "" + files.map { it.fileName }.sortedWith(NaturalOrder)).joinToString("\n")
    }

/**
 * What became of the files someone added: how many became books, which
 * couldn't be added and why, and which were already here, each under the
 * reason it shares with others. [added] and [already] are the words for
 * the first and the last of those.
 */
fun reportSummary(report: ImportReport, added: String, already: String): String = listOfNotNull(
    added.takeIf { report.added > 0 },
    failureSummary(report.failures).takeIf { it.isNotEmpty() },
    failureSummary(report.alreadyHere.map { ImportFailure(it, already, null) }).takeIf { it.isNotEmpty() },
).joinToString("\n\n")

/**
 * What became of the files someone added, wherever the import started:
 * which couldn't be added and why, and which were already here. Shown once
 * the last file is done, or once none has finished for a while, and not at
 * all when every file was simply added.
 */
@Composable
fun ImportFailureDialog() {
    val library = LocalApp.current.library
    val report by library.report.collectAsStateWithLifecycle()
    val shown by library.reportShown.collectAsStateWithLifecycle()
    if (!shown || !report.needsShowing) return
    val title = when {
        report.failures.isEmpty() -> stringResource(R.string.import_result_already_title)
        report.failures.size == 1 -> stringResource(R.string.import_result_failed_one)
        else -> stringResource(R.string.import_result_failed_many)
    }
    val summary = reportSummary(
        report,
        added = pluralStringResource(R.plurals.import_result_added, report.added, report.added),
        already = stringResource(R.string.import_result_already),
    )
    AlertDialog(
        onDismissRequest = library::dismissReport,
        confirmButton = { TextButton(onClick = library::dismissReport) { Text(stringResource(R.string.import_result_ok)) } },
        title = { Text(title) },
        // Many files can fail at once, so the list scrolls.
        text = { Text(summary, Modifier.verticalScroll(rememberScrollState())) },
    )
}

/**
 * How far you are once you've started, or else the [subtitle]. An unopened
 * item has no status: "New" under every cover means nothing.
 */
fun statusDetail(status: ReadingStatus, subtitle: String?, featured: Boolean = false): String? = when (status) {
    is ReadingStatus.InProgress -> {
        val percent = "${(status.fraction * 100).roundToInt().coerceIn(1, 99)}%"
        if (featured && subtitle != null) "$subtitle · $percent" else percent
    }
    ReadingStatus.Finished -> "Finished"
    ReadingStatus.New -> subtitle
}

/** The words under a cover: a title and one detail. */
@Composable
fun CoverCaption(title: String, detail: String?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // A one-shot's series is named after the book, and saying it twice reads as a glitch.
        if (detail != null && !detail.equals(title, ignoreCase = true)) {
            Text(
                detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A cover with its caption, used in every grid and shelf. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PublicationCell(
    title: String,
    detail: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    captionAlpha: Float = 1f,
    cover: @Composable () -> Unit,
) {
    Column(
        modifier
            .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick, onLongClickLabel = "More", onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(Metrics.captionSpacing),
    ) {
        cover()
        CoverCaption(title, detail, Modifier.alpha(captionAlpha))
    }
}
