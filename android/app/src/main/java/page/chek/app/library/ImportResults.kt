package page.chek.app.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What became of the files being added, and when to say so: once every
 * file is done, or once none has finished for [patienceMs], so a file
 * stalled where it comes from doesn't hold back what's known about the rest.
 *
 * Each file is said once. One that finishes while the result is up joins
 * it; one that finishes after it was dismissed starts the next result.
 */
internal class ImportResults(
    private val scope: CoroutineScope,
    private val patienceMs: Long,
    /** Whether any file is still being added. */
    private val inFlight: () -> Boolean,
) {
    private val _report = MutableStateFlow(ImportReport())
    val report: StateFlow<ImportReport> = _report.asStateFlow()

    private val _shown = MutableStateFlow(false)
    val shown: StateFlow<Boolean> = _shown.asStateFlow()
    private var showing: Job? = null

    fun record(change: (ImportReport) -> ImportReport) = _report.update(change)

    /** Call when a file is done, after it's no longer counted by [inFlight]. */
    fun fileFinished() {
        showing?.cancel()
        if (!_report.value.needsShowing) {
            // Books that were simply added need no message, and aren't counted in a later one.
            if (!inFlight()) _report.value = ImportReport()
            return
        }
        showing = scope.launch {
            if (inFlight()) delay(patienceMs)
            _shown.value = true
        }
    }

    fun dismiss() {
        // A result on its way up would otherwise open with nothing to say.
        showing?.cancel()
        _shown.value = false
        _report.value = ImportReport()
    }
}
