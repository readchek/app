package page.chek.app.reader

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekJson
import java.io.File

/** How the reader looks and reads, kept per series or publication. */
@Serializable
data class ReaderSettings(
    val fontScale: Double = 1.0,
    val theme: BookTheme = BookTheme.Automatic,
    val font: BookFont = BookFont.Original,
    val lineSpacing: LineSpacing = LineSpacing.Original,
    val margins: Margins = Margins.Regular,
    val readingMode: ReadingMode = ReadingMode.Automatic,
) {
    @Serializable
    enum class BookTheme(val label: String) {
        Automatic("Auto"), Light("Light"), Sepia("Sepia"), Dark("Dark");
    }

    @Serializable
    enum class BookFont(val label: String, val value: String) {
        Original("Original", "default"), Serif("Serif", "serif"), Sans("Sans Serif", "sans");
    }

    @Serializable
    enum class LineSpacing(val label: String, val value: Double) {
        Original("Original", 0.0), Compact("Compact", 1.3), Regular("Regular", 1.5), Relaxed("Relaxed", 1.75);
    }

    @Serializable
    enum class Margins(val label: String, val value: Double) {
        Narrow("Narrow", 0.5), Regular("Regular", 1.0), Wide("Wide", 1.6);
    }

    @Serializable
    enum class ReadingMode(val label: String, val footnote: String) {
        Automatic("Auto", "Follows the file or site, then the shape of the pages. Applies to this series."),
        Comic("Comic", "Pages turn left to right. Applies to this series."),
        Manga("Manga", "Pages turn right to left. Applies to this series."),
        Webtoon("Webtoon", "Pages scroll down in one column. Applies to this series."),
    }

    companion object {
        /** The text sizes the size buttons step through, as the web app's. */
        val sizes = listOf(0.8, 0.9, 1.0, 1.1, 1.25, 1.4, 1.6, 1.8, 2.0)
    }
}

/** The book theme to draw with, once Auto has followed the system. */
enum class ResolvedTheme(val value: String, val background: Color, val foreground: Color, val css: String) {
    Light("light", Color(0xFFFFFFFF), Color(0xFF1C1C1E), "#ffffff"),
    Sepia("sepia", Color(0xFFF5ECD9), Color(0xFF3B2F22), "#f5ecd9"),
    Dark("dark", Color(0xFF121212), Color(0xFFE5E5E7), "#121212");

    companion object {
        fun of(theme: ReaderSettings.BookTheme, systemDark: Boolean) = when (theme) {
            ReaderSettings.BookTheme.Automatic -> if (systemDark) Dark else Light
            ReaderSettings.BookTheme.Light -> Light
            ReaderSettings.BookTheme.Sepia -> Sepia
            ReaderSettings.BookTheme.Dark -> Dark
        }
    }
}

@Serializable
private data class StoredReaderSettings(val version: Int = 1, val settings: Map<String, ReaderSettings> = emptyMap())

/** Owns reader settings, keyed by [ReadingItem.settingsKey]. */
class ReaderSettingsStore(context: Context) {
    private val file = File(context.filesDir, "reader-settings.json")
    private val _all = MutableStateFlow(
        runCatching { ChekJson.decodeFromString<StoredReaderSettings>(file.readText()).settings }.getOrDefault(emptyMap())
    )
    val all: StateFlow<Map<String, ReaderSettings>> = _all.asStateFlow()

    fun settings(key: String): ReaderSettings = _all.value[key] ?: _all.value[DEFAULTS] ?: ReaderSettings()

    /** Saves for this key, and as the starting point for things not opened yet. */
    fun update(key: String, change: (ReaderSettings) -> ReaderSettings) {
        val next = change(settings(key))
        _all.value = _all.value + (key to next) + (DEFAULTS to next.copy(readingMode = ReaderSettings.ReadingMode.Automatic))
        runCatching {
            file.writeText(ChekJson.encodeToString(StoredReaderSettings.serializer(), StoredReaderSettings(settings = _all.value)))
        }
    }

    private companion object {
        const val DEFAULTS = "_defaults"
    }
}

val AppContainer.readerSettings: ReaderSettingsStore get() = single { ReaderSettingsStore(it.context) }
