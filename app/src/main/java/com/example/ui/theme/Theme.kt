package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = IndigoPrimary,
    onPrimary = OnIndigoPrimary,
    primaryContainer = IndigoContainer,
    onPrimaryContainer = OnIndigoContainer,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracottaSecondary,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = PalmGoldTertiary,
    onTertiary = OnPalmGoldTertiary,
    tertiaryContainer = PalmGoldContainer,
    onTertiaryContainer = OnPalmGoldContainer,
    background = WarmIvoryBackground,
    onBackground = InkOnBackground,
    surface = PaperSurface,
    onSurface = InkOnBackground,
    surfaceVariant = PaperSurfaceLow,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = PaperSurfaceLowest,
    surfaceContainerLow = PaperSurfaceLow,
    surfaceContainer = PaperSurfaceLow,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = PaperSurfaceHighest,
    outline = PaperOutline,
    outlineVariant = PaperOutlineVariant,
    error = ErrorCrimson,
    onError = OnIndigoPrimary,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = IndigoPrimaryDark,
    onPrimary = OnIndigoPrimaryDark,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = OnIndigoContainerDark,
    secondary = TerracottaSecondaryDark,
    onSecondary = OnTerracottaSecondaryDark,
    secondaryContainer = TerracottaContainerDark,
    onSecondaryContainer = OnTerracottaContainerDark,
    tertiary = PalmGoldTertiaryDark,
    onTertiary = OnPalmGoldTertiaryDark,
    tertiaryContainer = PalmGoldContainerDark,
    onTertiaryContainer = OnPalmGoldContainerDark,
    background = CharcoalBackgroundDark,
    onBackground = IvoryOnBackgroundDark,
    surface = CharcoalBackgroundDark,
    onSurface = IvoryOnBackgroundDark,
    surfaceVariant = CharcoalSurfaceLowDark,
    onSurfaceVariant = IvoryMutedDark,
    surfaceContainerLowest = CharcoalSurfaceLowestDark,
    surfaceContainerLow = CharcoalSurfaceLowDark,
    surfaceContainer = CharcoalSurfaceLowDark,
    surfaceContainerHigh = CharcoalSurfaceHighDark,
    surfaceContainerHighest = CharcoalSurfaceHighestDark,
    outline = CharcoalOutlineDark,
    outlineVariant = CharcoalOutlineVariantDark,
    error = ErrorDark,
    onError = ErrorContainerDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TamilEpubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Use our intentional editorial manuscript palette consistently instead of overriding with wallpaper dynamic color.
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
