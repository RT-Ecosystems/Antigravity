package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class AntigravityExtendedColors(
    val accent: Color = IceBlueAccent,
    val accentContainer: Color = IceBlueContainer,
    val statusReady: Color = StatusReadyGreen,
    val statusReadyBg: Color = StatusReadyBg,
    val statusBooting: Color = StatusBootingIce,
    val statusBootingBg: Color = StatusBootingBg,
    val statusError: Color = StatusErrorCoral,
    val statusErrorBg: Color = StatusErrorBg,
    val statusStopped: Color = StatusStoppedZinc,
    val diffAddedBg: Color = DiffAddedBg,
    val diffAddedText: Color = DiffAddedText,
    val diffRemovedBg: Color = DiffRemovedBg,
    val diffRemovedText: Color = DiffRemovedText,
    val diffHunkBg: Color = DiffHunkBg,
    val diffHunkText: Color = DiffHunkText,
    val syntaxKeyword: Color = SyntaxKeyword,
    val syntaxString: Color = SyntaxString,
    val syntaxComment: Color = SyntaxComment,
    val syntaxNumber: Color = SyntaxNumber,
    val syntaxType: Color = SyntaxType,
    val syntaxAnnotation: Color = SyntaxAnnotation,
    val syntaxPlain: Color = SyntaxPlain,
    val textMuted: Color = TextMuted,
    val hairline: Color = ObsidianHairline,
    val hairlineFocused: Color = ObsidianHairlineFocused
)

val LocalAntigravityColors = staticCompositionLocalOf { AntigravityExtendedColors() }

private val AntigravityDarkColorScheme = darkColorScheme(
    primary = PureWhitePrimary,
    onPrimary = ObsidianOnWhite,
    primaryContainer = WhiteSubtleContainer,
    onPrimaryContainer = WhiteOnSubtleContainer,
    secondary = ZincSecondary,
    onSecondary = ZincOnSecondary,
    secondaryContainer = ZincSecondaryContainer,
    onSecondaryContainer = ZincOnSecondaryContainer,
    tertiary = IceBlueAccent,
    onTertiary = IceBlueOnAccent,
    tertiaryContainer = IceBlueContainer,
    onTertiaryContainer = IceBlueOnContainer,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceContainer,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianHairline,
    outline = ObsidianHairlineFocused,
    outlineVariant = ObsidianHairline,
    error = StatusErrorCoral,
    onError = ObsidianBackground,
    errorContainer = StatusErrorBg,
    onErrorContainer = DiffRemovedText
)

private val AntigravityShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AntigravityTheme(
    content: @Composable () -> Unit
) {
    val extendedColors = AntigravityExtendedColors()
    CompositionLocalProvider(LocalAntigravityColors provides extendedColors) {
        MaterialTheme(
            colorScheme = AntigravityDarkColorScheme,
            typography = AntigravityTypography,
            shapes = AntigravityShapes,
            content = content
        )
    }
}
