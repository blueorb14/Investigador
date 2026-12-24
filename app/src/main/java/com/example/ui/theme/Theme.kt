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
    primary = TealInkPrimary,
    onPrimary = OnTealInk,
    primaryContainer = TealMistContainer,
    onPrimaryContainer = OnTealMistContainer,
    secondary = AmberSecondary,
    onSecondary = OnAmberSecondary,
    secondaryContainer = AmberSandContainer,
    onSecondaryContainer = OnAmberSandContainer,
    tertiary = SageTertiary,
    onTertiary = OnSageTertiary,
    tertiaryContainer = SageLeafContainer,
    onTertiaryContainer = OnSageLeafContainer,
    background = PaperBackground,
    onBackground = CarbonInk,
    surface = PaperSurface,
    onSurface = CarbonInk,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = PaperContainerLowest,
    surfaceContainerLow = PaperContainerLow,
    surfaceContainer = PaperContainer,
    surfaceContainerHigh = PaperContainerHigh,
    surfaceContainerHighest = PaperContainerHighest,
    outline = HairlineOutline,
    outlineVariant = HairlineOutlineVariant,
    error = VermilionError,
    onError = OnVermilionError,
    errorContainer = VermilionContainer,
    onErrorContainer = OnVermilionContainer
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkTealPrimary,
    onPrimary = DarkOnTeal,
    primaryContainer = DarkTealContainer,
    onPrimaryContainer = DarkOnTealContainer,
    secondary = DarkAmberSecondary,
    onSecondary = DarkOnAmber,
    secondaryContainer = DarkAmberContainer,
    onSecondaryContainer = DarkOnAmberContainer,
    tertiary = DarkSageTertiary,
    onTertiary = DarkOnSage,
    tertiaryContainer = DarkSageContainer,
    onTertiaryContainer = DarkOnSageContainer,
    background = NightBackground,
    onBackground = ChalkInk,
    surface = NightSurface,
    onSurface = ChalkInk,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = PewterMuted,
    surfaceContainerLowest = NightContainerLowest,
    surfaceContainerLow = NightContainerLow,
    surfaceContainer = NightContainer,
    surfaceContainerHigh = NightContainerHigh,
    surfaceContainerHighest = NightContainerHighest,
    outline = NightOutline,
    outlineVariant = NightOutlineVariant,
    error = DarkVermilionError,
    onError = DarkOnVermilion,
    errorContainer = DarkVermilionContainer,
    onErrorContainer = DarkOnVermilionContainer
)

private val ResearchHubShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun ResearchHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ResearchHubTypography,
        shapes = ResearchHubShapes,
        content = content
    )
}
