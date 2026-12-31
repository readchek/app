package page.chek.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import page.chek.app.R

/**
 * Chek's brand, shared with the iOS app, the web app and chek.page:
 * electric blue, paper and mist, butter for the odd aside. Text stays in
 * the system font so the app feels like Android; Bricolage is kept for the
 * large screen titles, where the brand shows.
 */
object Brand {
    val Blue = Color(0xFF2448E8)
    val BlueDark = Color(0xFF5B78FF)
    val Paper = Color(0xFFFAFAF7)
    val Ink = Color(0xFF171820)
    val Mist = Color(0xFFEEF0F8)
    val Butter = Color(0xFFEFF3AD)
    val Night = Color(0xFF0E0F15)
    /** Chibi Manga's green, for readers who came from it: iOS's ChibiMangaAccent, converted from Display P3. */
    val ChibiGreen = Color(0xFF175E3F)
    val ChibiGreenDark = Color(0xFF4ED09F)
}

val Bricolage = FontFamily(Font(R.font.bricolage_700, FontWeight.Bold))

/** Colors Material doesn't have a slot for. */
@Immutable
data class ChekColors(
    val butter: Color,
    val onButter: Color,
    val success: Color,
    val link: Color,
    /** Behind the text of filled buttons and picked choices. The dark-mode accent is too light for text to sit on. */
    val fill: Color,
    val onFill: Color,
)

val LocalChekColors = staticCompositionLocalOf {
    ChekColors(Brand.Butter, Brand.Ink, Color(0xFF1F7A4D), Brand.Blue, Brand.Blue, Brand.Paper)
}

private fun lightScheme(t: AppTheme): ColorScheme = lightColorScheme(
    primary = t.light,
    onPrimary = Brand.Paper,
    primaryContainer = t.lightTints.container,
    onPrimaryContainer = t.lightTints.onContainer,
    secondary = t.light,
    onSecondary = Brand.Paper,
    // Tonal buttons and the navigation bar's selected pill: tinted enough to read against
    // the bar's surfaceContainer, where plain mist all but vanished.
    secondaryContainer = t.lightTints.secondaryContainer,
    onSecondaryContainer = t.lightTints.onSecondaryContainer,
    tertiary = Color(0xFF6B6F00),
    tertiaryContainer = Brand.Butter,
    onTertiaryContainer = Brand.Ink,
    background = Brand.Paper,
    onBackground = Brand.Ink,
    surface = Brand.Paper,
    onSurface = Brand.Ink,
    surfaceVariant = Brand.Mist,
    onSurfaceVariant = Color(0xFF60616D),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F6F9),
    surfaceContainer = Color(0xFFF1F2F7),
    surfaceContainerHigh = Brand.Mist,
    surfaceContainerHighest = Color(0xFFE6E8F1),
    surfaceBright = Color.White,
    // The edge of a field or a switch, dark enough to find (3:1). Dividers are outlineVariant.
    outline = Color(0xFF7F8296),
    outlineVariant = Color(0xFFE3E5EE),
    error = Color(0xFFC4321F),
    onError = Brand.Paper,
)

private fun darkScheme(t: AppTheme): ColorScheme = darkColorScheme(
    primary = t.dark,
    onPrimary = t.onDark,
    // Deep rather than vivid, so floating buttons and empty-state shapes sit calmly on the night background.
    primaryContainer = t.darkTints.container,
    onPrimaryContainer = t.darkTints.onContainer,
    secondary = t.dark,
    onSecondary = t.onDark,
    secondaryContainer = t.darkTints.secondaryContainer,
    onSecondaryContainer = t.darkTints.onSecondaryContainer,
    tertiary = Color(0xFFE4E99A),
    tertiaryContainer = Color(0xFFE4E99A),
    onTertiaryContainer = Brand.Ink,
    background = Brand.Night,
    onBackground = Color(0xFFECEDF3),
    surface = Brand.Night,
    onSurface = Color(0xFFECEDF3),
    surfaceVariant = Color(0xFF20232F),
    onSurfaceVariant = Color(0xFF9C9EAC),
    surfaceContainerLowest = Color(0xFF0A0B10),
    surfaceContainerLow = Color(0xFF13141B),
    surfaceContainer = Color(0xFF171922),
    surfaceContainerHigh = Color(0xFF20232F),
    surfaceContainerHighest = Color(0xFF292C3A),
    surfaceBright = Color(0xFF262937),
    outline = Color(0xFF737890),
    outlineVariant = Color(0xFF262937),
    error = Color(0xFFFF9A8A),
    onError = Brand.Ink,
)

/** The color the app's controls take, chosen in Settings. */
enum class AppTheme(
    val light: Color,
    val dark: Color,
    /** Text and icons on the dark-mode accent. */
    val onDark: Color,
    /** Behind text in dark mode, where [dark] itself may leave the text under 4.5:1. */
    val darkFill: Color,
    val lightTints: Tints,
    val darkTints: Tints,
) {
    Chek(
        Brand.Blue, Brand.BlueDark, Brand.Paper, Brand.Blue,
        Tints(Color(0xFFDDE3FF), Color(0xFF0B1F8A), Color(0xFFDCE1F8), Color(0xFF14183A)),
        // Deep rather than vivid, so floating buttons and empty-state shapes sit calmly on the night background.
        Tints(Color(0xFF223079), Color(0xFFDDE3FF), Color(0xFF2C3352), Color(0xFFDDE3FF)),
    ),
    // The dark-mode mint is light, so what sits on it is ink, not paper.
    ChibiManga(
        Brand.ChibiGreen, Brand.ChibiGreenDark, Brand.Ink, Brand.ChibiGreenDark,
        Tints(Color(0xFFCFEBDC), Color(0xFF0A2E1E), Color(0xFFD6EADF), Color(0xFF112A1D)),
        Tints(Color(0xFF184A34), Color(0xFFC9F2DD), Color(0xFF233A2F), Color(0xFFD2EFE0)),
    ),
}

/**
 * The tinted fills that go with an accent: floating buttons and empty-state
 * shapes (container), tonal buttons and the navigation bar's selected pill
 * (secondary container). Kept per theme so the green look has no blue in it.
 */
@Immutable
data class Tints(
    val container: Color,
    val onContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
)

/** Light, dark, or whatever the system uses. */
enum class ColorMode { System, Light, Dark }

/**
 * Chek's theme on Material 3 Expressive: the expressive motion scheme
 * (springs), rounder shapes, and Chek's colors, or the phone's own
 * wallpaper colors when someone asks for them in Settings.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChekTheme(
    theme: AppTheme = AppTheme.Chek,
    mode: ColorMode = ColorMode.System,
    phoneColors: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ColorMode.System -> isSystemInDarkTheme()
        ColorMode.Light -> false
        ColorMode.Dark -> true
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Dynamic color needs Android 12; older phones keep Chek's colors.
    val fromPhone = phoneColors && android.os.Build.VERSION.SDK_INT >= 31
    val scheme = when {
        fromPhone ->
            if (dark) androidx.compose.material3.dynamicDarkColorScheme(context)
            else androidx.compose.material3.dynamicLightColorScheme(context)
        dark -> darkScheme(theme)
        else -> lightScheme(theme)
    }
    val base = Typography()
    val typography = base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = Bricolage, fontWeight = FontWeight.Bold),
        headlineLarge = base.headlineLarge.copy(fontFamily = Bricolage, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontFamily = Bricolage, fontWeight = FontWeight.Bold),
    )
    // The phone's own colors already pair a fill with text that reads on it.
    val fill = if (dark && !fromPhone) theme.darkFill else scheme.primary
    val extra = if (dark) {
        ChekColors(Color(0xFFE4E99A), Brand.Ink, Color(0xFF6FD3A0), theme.dark, fill, scheme.onPrimary)
    } else {
        ChekColors(Brand.Butter, Brand.Ink, Color(0xFF1F7A4D), theme.light, fill, scheme.onPrimary)
    }
    // The bar icons follow the app's own light or dark choice, which the
    // window theme and enableEdgeToEdge can't see.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalChekColors provides extra) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            shapes = ChekShapes,
            typography = typography,
            content = content,
        )
    }
}

/** Material 3 Expressive's rounder corners. */
val ChekShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** The style of a large screen title: Bricolage, like chek.page. */
val TitleStyle: TextStyle
    @Composable get() = MaterialTheme.typography.headlineMedium
