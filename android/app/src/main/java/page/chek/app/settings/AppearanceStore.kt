package page.chek.app.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import page.chek.app.AppContainer
import page.chek.app.data.api.ChekJson
import page.chek.app.ui.theme.AppTheme
import page.chek.app.ui.theme.ColorMode
import java.io.File

@Serializable
data class Appearance(
    val version: Int = 1,
    val theme: AppTheme = AppTheme.Chek,
    val colorMode: ColorMode = ColorMode.System,
    /** Use the phone's wallpaper colors instead of Chek's (Android 12+). */
    val phoneColors: Boolean = false,
)

/** Owns the app's color choices from Settings. */
class AppearanceStore(context: Context) {
    private val file = File(context.filesDir, "appearance.json")
    private val _state = MutableStateFlow(
        runCatching { ChekJson.decodeFromString<Appearance>(file.readText()) }.getOrDefault(Appearance())
    )
    val state: StateFlow<Appearance> = _state.asStateFlow()

    fun update(change: (Appearance) -> Appearance) {
        _state.value = change(_state.value)
        file.writeText(ChekJson.encodeToString(Appearance.serializer(), _state.value))
    }
}

val AppContainer.appearance: AppearanceStore get() = single { AppearanceStore(it.context) }
