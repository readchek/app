package page.chek.app.settings

import android.net.Uri
import android.os.Build

/**
 * The bug form in readchek/chek, the one place problems with any part of
 * Chek are reported, with the fields Settings already knows filled in.
 */
object ProblemReport {
    fun url(version: String): Uri = Uri.parse("https://github.com/readchek/chek/issues/new").buildUpon()
        .appendQueryParameter("template", "bug.yml")
        // The form has no Android option yet; GitHub only fills a dropdown by one of its own options.
        .appendQueryParameter("area", "Something else")
        .appendQueryParameter("version", "Android app $version")
        .appendQueryParameter("device", "${Build.MANUFACTURER} ${Build.MODEL} on Android ${Build.VERSION.RELEASE}")
        .build()
}
