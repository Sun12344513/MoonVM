package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val MoonVmDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = ElectricBlueContainer,
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = LuminousCyan,
    onSecondary = Color(0xFF04222A),
    secondaryContainer = CyanContainer,
    onSecondaryContainer = Color(0xFFA5F3FC),
    tertiary = StatusRunning,
    onTertiary = Color(0xFF04241A),
    tertiaryContainer = StatusRunningContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceElevated,
    surfaceContainerHigh = SlateSurfaceHigh,
    surfaceContainerHighest = Color(0xFF253244),
    outline = GlassBorder,
    outlineVariant = GlassBorderSubtle,
    error = StatusError,
    onError = Color(0xFFFFFFFF),
    errorContainer = StatusErrorContainer,
    onErrorContainer = Color(0xFFFECACA)
)

val MoonVmShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun MoonVMTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = MoonVmDarkColorScheme,
        typography = MoonVmTypography,
        shapes = MoonVmShapes
    ) {
        CompositionLocalProvider(LocalContentColor provides TextPrimary) {
            content()
        }
    }
}
