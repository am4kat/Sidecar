package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class SidecarSemanticColors(
    val warningContainer: Color,
    val onWarningContainer: Color,
    val passContainer: Color,
    val onPassAccent: Color,
    val holdContainer: Color,
    val onHoldAccent: Color,
    val softGlassNavigation: Color,
    val solidNavigation: Color,
)

val LocalSidecarSemantics = staticCompositionLocalOf {
    SidecarSemanticColors(
        warningContainer = LightWarningContainer,
        onWarningContainer = LightOnWarningContainer,
        passContainer = LightPassContainer,
        onPassAccent = LightOnPassAccent,
        holdContainer = LightHoldContainer,
        onHoldAccent = LightOnHoldAccent,
        softGlassNavigation = LightSoftGlassNav,
        solidNavigation = LightSurface,
    )
}

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
)

private val SidecarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun SidecarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantics = if (darkTheme) {
        SidecarSemanticColors(
            warningContainer = DarkWarningContainer,
            onWarningContainer = DarkOnWarningContainer,
            passContainer = DarkPassContainer,
            onPassAccent = DarkOnPassAccent,
            holdContainer = DarkHoldContainer,
            onHoldAccent = DarkOnHoldAccent,
            softGlassNavigation = DarkSoftGlassNav,
            solidNavigation = DarkSurface,
        )
    } else {
        SidecarSemanticColors(
            warningContainer = LightWarningContainer,
            onWarningContainer = LightOnWarningContainer,
            passContainer = LightPassContainer,
            onPassAccent = LightOnPassAccent,
            holdContainer = LightHoldContainer,
            onHoldAccent = LightOnHoldAccent,
            softGlassNavigation = LightSoftGlassNav,
            solidNavigation = LightSurface,
        )
    }

    CompositionLocalProvider(LocalSidecarSemantics provides semantics) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = SidecarShapes,
            content = content,
        )
    }
}
