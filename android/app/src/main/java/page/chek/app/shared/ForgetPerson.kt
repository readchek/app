package page.chek.app.shared

import page.chek.app.AppContainer
import page.chek.app.reader.progress

/**
 * Removes what this device keeps for whoever was signed in to [account],
 * after someone else signs in: their downloads, places and the server's
 * last answers. Their reading positions stay on the library.
 */
suspend fun AppContainer.forgetPerson(account: String) {
    downloads.removeAll(account)
    progress.positions.value.keys
        .filter { it.startsWith("server/$account/") || it.startsWith("source/$account/") }
        .forEach { progress.remove(it) }
    serverProgress.forget(account)
    Snapshot.deleteAll(context, account)
}
