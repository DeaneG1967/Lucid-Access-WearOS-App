package com.droid.lucidgravitywatch.theme

import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LucidWatchDarkScheme = ColorScheme(
    primary = EurekaGold,
    onPrimary = ObsidianBlack,
    secondary = CryoBlue,
    onSecondary = ObsidianBlack,
    tertiary = AuroraGreen,
    background = ObsidianBlack,
    onBackground = LucidPlatinum,
    surfaceContainerLow = StealthSurface,
    onSurface = LucidPlatinum,
    surfaceContainer = StealthCard,
    onSurfaceVariant = LucidSilver,
    error = CrimsonAlert,
    onError = Color.White
)

@Composable
fun LucidGravityWatchTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LucidWatchDarkScheme,
        typography = Typography,
        content = content
    )
}
