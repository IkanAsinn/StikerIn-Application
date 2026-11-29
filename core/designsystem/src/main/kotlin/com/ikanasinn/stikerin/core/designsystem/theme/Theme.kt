package com.ikanasinn.stikerin.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.dp
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinPalette as P

private val LightColors = lightColorScheme(
    primary = P.Zinc900,
    onPrimary = P.White,
    primaryContainer = P.Zinc100,
    onPrimaryContainer = P.Zinc900,
    secondary = P.Zinc600,
    onSecondary = P.White,
    secondaryContainer = P.Zinc100,
    onSecondaryContainer = P.Zinc900,
    tertiary = P.Zinc900,
    onTertiary = P.White,
    background = P.Zinc100,
    onBackground = P.Zinc900,
    surface = P.White,
    onSurface = P.Zinc900,
    surfaceVariant = P.Zinc100,
    onSurfaceVariant = P.Zinc600,
    surfaceContainerLowest = P.White,
    surfaceContainerLow = P.White,
    surfaceContainer = P.White,
    surfaceContainerHigh = P.White,
    surfaceContainerHighest = P.Zinc100,
    surfaceBright = P.White,
    surfaceDim = P.Zinc100,
    surfaceTint = P.White,
    inverseSurface = P.Zinc900,
    inverseOnSurface = P.Zinc50,
    outline = P.Zinc200,
    outlineVariant = P.Zinc200,
    error = P.Error,
    onError = P.White,
    scrim = P.Zinc950,
)

private val DarkColors = darkColorScheme(
    primary = P.Zinc50,
    onPrimary = P.Zinc900,
    primaryContainer = P.Zinc800,
    onPrimaryContainer = P.Zinc50,
    secondary = P.Zinc400,
    onSecondary = P.Zinc900,
    secondaryContainer = P.Zinc800,
    onSecondaryContainer = P.Zinc50,
    tertiary = P.Zinc50,
    onTertiary = P.Zinc900,
    background = P.Zinc950,
    onBackground = P.Zinc50,
    surface = P.Zinc900,
    onSurface = P.Zinc50,
    surfaceVariant = P.Zinc800,
    onSurfaceVariant = P.Zinc400,
    surfaceContainerLowest = P.Zinc950,
    surfaceContainerLow = P.Zinc900,
    surfaceContainer = P.Zinc900,
    surfaceContainerHigh = P.Zinc800,
    surfaceContainerHighest = P.Zinc800,
    surfaceBright = P.Zinc800,
    surfaceDim = P.Zinc950,
    surfaceTint = P.Zinc900,
    inverseSurface = P.Zinc50,
    inverseOnSurface = P.Zinc900,
    outline = P.Zinc700,
    outlineVariant = P.Zinc800,
    error = P.ErrorDark,
    onError = P.Zinc900,
    scrim = P.Zinc950,
)

val StikerinShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Composable
fun StikerinTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalStikerinExtraColors provides if (darkTheme) DarkExtraColors else LightExtraColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = StikerinTypography,
            shapes = StikerinShapes,
            content = content,
        )
    }
}

object StikerinTheme {
    val extraColors: StikerinExtraColors
        @Composable @ReadOnlyComposable
        get() = LocalStikerinExtraColors.current
}
