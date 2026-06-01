package moe.ryoha.audixa.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AudixaColorScheme = lightColorScheme(
    primary = AudixaTeal,
    onPrimary = Color.White,
    primaryContainer = AudixaTealSoft,
    onPrimaryContainer = AudixaInk,
    secondary = AudixaInk,
    onSecondary = Color.White,
    secondaryContainer = AudixaSurface,
    onSecondaryContainer = AudixaInk,
    tertiary = AudixaWarning,
    onTertiary = Color.White,
    background = AudixaCream,
    onBackground = AudixaText,
    surface = AudixaSurface,
    onSurface = AudixaText,
    surfaceVariant = AudixaSurface,
    onSurfaceVariant = AudixaMuted,
    outline = AudixaLine,
    outlineVariant = AudixaLine,
    error = Color(0xFFB42318),
    onError = Color.White
)

@Composable
fun AudixaTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AudixaColorScheme,
        typography = Typography,
        content = content
    )
}
