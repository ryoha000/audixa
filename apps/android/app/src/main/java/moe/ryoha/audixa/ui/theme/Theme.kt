package moe.ryoha.audixa.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Teal80,
    secondary = Slate80,
    tertiary = Amber80,
    background = Ink10,
    surface = Color(0xFF17211F),
    surfaceVariant = Color(0xFF26312F),
    onBackground = White98,
    onSurface = White98,
    onSurfaceVariant = Mist90,
    outline = Color(0xFF7C8A87)
)

private val LightColorScheme = lightColorScheme(
    primary = Teal40,
    secondary = Slate40,
    tertiary = Amber40,
    background = Mist95,
    surface = White98,
    surfaceVariant = Mist90,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Ink10,
    onSurface = Ink10,
    onSurfaceVariant = Ink30,
    outline = Color(0xFF8A9491)

    /*
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    */
)

@Composable
fun AudixaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
