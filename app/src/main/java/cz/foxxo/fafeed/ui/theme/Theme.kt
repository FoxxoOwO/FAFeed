package cz.foxxo.fafeed.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"

val FaBlue = Color(0xFF7FB2E5)
val FaBlueAccessible = Color(0xFF1D5FA7)
val FaOrange = Color(0xFFF5A623)
val RatingGeneral = Color(0xFF4CAF50)
val RatingMature = Color(0xFFFFA000)
val RatingAdult = Color(0xFFE53935)

private val DarkColors = darkColorScheme(
    primary = FaBlue,
    onPrimary = Color(0xFF06121F),
    primaryContainer = Color(0xFF17344D),
    onPrimaryContainer = Color(0xFFD5E7F8),
    secondary = FaOrange,
    onSecondary = Color(0xFF2A1A00),
    background = Color(0xFF0E1216),
    onBackground = Color(0xFFE6EAF0),
    surface = Color(0xFF14191F),
    onSurface = Color(0xFFE6EAF0),
    surfaceVariant = Color(0xFF1E262E),
    onSurfaceVariant = Color(0xFFAEB9C4),
    outline = Color(0xFF35414C),
)

private val LightColors = lightColorScheme(
    primary = FaBlueAccessible,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FA),
    onPrimaryContainer = Color(0xFF0A2A4D),
    secondary = FaOrange,
    onSecondary = Color(0xFF2A1A00),
    background = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEDF0F4),
    onSurfaceVariant = Color(0xFF49525B),
    outline = Color(0xFFCBD3DC),
)

@Composable
fun FaTheme(
    theme: String = THEME_SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (theme) {
        THEME_LIGHT -> false
        THEME_DARK -> true
        else -> isSystemInDarkTheme()
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

fun ratingColor(rating: String): Color = when (rating.trim().lowercase()) {
    "adult" -> RatingAdult
    "mature" -> RatingMature
    else -> RatingGeneral
}

fun ratingLabel(rating: String): String = when (rating.trim().lowercase()) {
    "adult" -> "ADULT"
    "mature" -> "MATURE"
    else -> "GENERAL"
}
