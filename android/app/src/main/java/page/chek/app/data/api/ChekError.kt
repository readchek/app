package page.chek.app.data.api

/** What can go wrong talking to a Chek server, in terms the app acts on. */
sealed class ChekError(message: String) : Exception(message) {
    /** The session ended or was never valid; signing in again fixes it. */
    data object Unauthorized : ChekError("Signed Out")
    data object NotFound : ChekError("No Longer Available")
    /** Another device saved a position first. */
    data class ProgressConflict(val current: ChekApi.Progress) : ChekError("Position Saved on Another Device")
    data class Server(val status: Int, val code: String?) : ChekError("Couldn't Load Content")
    /** The server couldn't be reached. */
    data class Offline(val reason: Throwable) : ChekError("Couldn't Connect")
    /** The answer wasn't what the contract describes. */
    data object InvalidResponse : ChekError("Couldn't Load Content")

    /** A short title for an error screen. */
    val title: String get() = when (this) {
        is Server -> when (code) {
            "demo_account" -> "Sample Library Can't Be Changed"
            "source_failed" -> "Site Not Responding"
            "source_unavailable" -> "Site Not Available"
            else -> "Couldn't Load Content"
        }
        else -> message ?: "Couldn't Load Content"
    }

    /** What the reader can do about it. */
    val recovery: String? get() = when (this) {
        Unauthorized -> "Sign in to keep reading."
        NotFound -> "It may have been moved or removed from the library."
        is Offline -> "Check your internet connection and try again."
        is Server -> when (code) {
            "source_failed" -> "Try again later. If it keeps happening, look for an update in Sites."
            "source_unavailable" -> "It may have been removed from this library."
            else -> "Try again later. If this keeps happening, contact the library's administrator."
        }
        InvalidResponse -> "Try again later. If this keeps happening, contact the library's administrator."
        is ProgressConflict -> null
    }
}

/** Any failure as a [ChekError], so screens handle one type. */
fun Throwable.asChekError(): ChekError = this as? ChekError ?: ChekError.Offline(this)
